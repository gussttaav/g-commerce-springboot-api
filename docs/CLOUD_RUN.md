# Deploying to Google Cloud Run

This guide runs the API without a server of its own: the containers only run while there are requests, and the data is
in managed services. For the traffic of a demo, everything fits in the free plans.

| Part | Service |
|---|---|
| API | Cloud Run service `g-commerce-api`, at most one instance, none while idle |
| Daily demo data reset, monthly key rotation | Cloud Run jobs `reset-demo-data` and `rotate-keys`, started by Cloud Scheduler |
| MySQL | TiDB Cloud Starter (MySQL-compatible) |
| Redis | Upstash |
| Passwords and the key encryption secret | Secret Manager |
| Image | Docker Hub, fetched through an Artifact Registry remote repository |
| Deployments | `.github/workflows/cloud-run-deploy.yml`, signed in with Workload Identity Federation |

The image is the one of the other deployments, with the `cloud` profile (`application.yml`): it listens on `$PORT`,
takes the client IP address from the proxy, requires TLS for MySQL and Redis, logs only to the console, and turns the
in-app schedules off, since no instance may be running at the scheduled time.

**Limits of this setup**

- The first request after an idle period waits for the application to start. The image has a class data sharing archive
  and the `cloud` profile only uses the JVM's fast compiler, which cut the startup to about a third in local tests.
- The rate limits are kept in memory, so they need `--max-instances 1` and start over with each new instance.

## 1. Database

1. Create a **TiDB Cloud Starter** instance in a European region, and note its host and user prefix.
2. Load the schema and the demo data as the root user. The collation matters: TiDB's default one is case-sensitive, so
   searches and emails would be too.

   ```bash
   export TIDB_HOST=your-host TIDB_PREFIX=your-prefix
   tidb() { mysql -h "$TIDB_HOST" -P 4000 -u "$TIDB_PREFIX.root" -p --default-character-set=utf8mb4 \
     --ssl-mode=VERIFY_IDENTITY --ssl-ca=/etc/ssl/certs/ca-certificates.crt "$@"; }

   tidb -e 'CREATE DATABASE shopping CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci'
   tidb shopping < mysql-init/shopping_db.sql
   tidb shopping < src/main/resources/db/demo-data.sql
   ```

3. Create the user of the application, which can't change the schema. Run `tidb` and enter, with your prefix and a
   generated password:

   ```sql
   CREATE USER 'your-prefix.app'@'%' IDENTIFIED BY 'a-generated-password';
   GRANT SELECT, INSERT, UPDATE, DELETE ON shopping.* TO 'your-prefix.app'@'%';
   ```

## 2. Redis

Create an **Upstash** Redis database in a nearby region. Keep **eviction disabled**: Redis holds the JWT signing keys and
the token blacklist. Note the host and the password; the port is 6379, with TLS.

## 3. Google Cloud project

Create a project with a billing account, and a budget with alerts (it only warns: what limits the cost is the maximum of
one instance). Then:

```bash
export PROJECT_ID=your-project REGION=europe-west1
export IMAGE="$REGION-docker.pkg.dev/$PROJECT_ID/dockerhub/gussttaav/g-commerce-backend:latest"
gcloud config set project "$PROJECT_ID"
gcloud config set run/region "$REGION"
gcloud services enable run.googleapis.com secretmanager.googleapis.com cloudscheduler.googleapis.com \
  artifactregistry.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
```

Create the repository through which Cloud Run gets the image from Docker Hub. Deploying a `docker.io` image directly uses a
mirror that may answer "not found" for a tag that was just pushed. The policy deletes the old copies:

```bash
gcloud artifacts repositories create dockerhub --location "$REGION" --repository-format docker \
  --mode remote-repository --remote-docker-repo DOCKER-HUB
cat > cleanup.json <<'JSON'
[
  {"name": "delete-old", "action": {"type": "Delete"}, "condition": {"tagState": "any", "olderThan": "7d"}},
  {"name": "keep-recent", "action": {"type": "Keep"}, "mostRecentVersions": {"keepCount": 2}}
]
JSON
gcloud artifacts repositories set-cleanup-policies dockerhub --location "$REGION" --policy cleanup.json --no-dry-run
```

Create the service account of the application and its secrets. Each command waits for you to paste the value, so it isn't
kept in the shell history:

```bash
gcloud iam service-accounts create g-commerce-app
export APP_SA="g-commerce-app@$PROJECT_ID.iam.gserviceaccount.com"

for secret in mysql-password redis-password oauth2-key-encryption-secret; do
  read -rsp "$secret: " value; echo
  printf '%s' "$value" | gcloud secrets create "$secret" --data-file=-
  gcloud secrets add-iam-policy-binding "$secret" \
    --member "serviceAccount:$APP_SA" --role roles/secretmanager.secretAccessor
done; unset value
```

Generate the value of `oauth2-key-encryption-secret` with `openssl rand -base64 32`.

## 4. Service and jobs

Write the settings that aren't secret to `cloud-run.env.yaml`, outside the repository:

```yaml
SPRING_PROFILES_ACTIVE: cloud
MYSQL_HOST: your-tidb-host:4000
MYSQL_USER: your-prefix.app
REDIS_HOST: your-upstash-host
CORS_ALLOWED_ORIGINS: https://g-commerce-front-web-no-framework.vercel.app,https://g-commerce-api-docs.vercel.app
DEMO_PROTECTED_ACCOUNTS: admin@example.com,john@example.com
```

Create the service, and the two jobs with the same settings plus the task to run:

```bash
export ENV_FILE=path/to/cloud-run.env.yaml
export SECRETS=MYSQL_PASSWORD=mysql-password:latest,REDIS_PASSWORD=redis-password:latest,OAUTH2_KEY_ENCRYPTION_SECRET=oauth2-key-encryption-secret:latest

gcloud run deploy g-commerce-api --image "$IMAGE" --service-account "$APP_SA" \
  --env-vars-file "$ENV_FILE" --set-secrets "$SECRETS" \
  --cpu 1 --memory 1Gi --cpu-boost --min-instances 0 --max-instances 1 --allow-unauthenticated \
  --startup-probe httpGet.path=/actuator/health/readiness,httpGet.port=8080,periodSeconds=2,timeoutSeconds=2,failureThreshold=60

for task in reset-demo-data rotate-keys; do
  gcloud run jobs create "$task" --image "$IMAGE" --service-account "$APP_SA" \
    --env-vars-file "$ENV_FILE" --set-secrets "$SECRETS" \
    --cpu 1 --memory 1Gi --max-retries 1 --task-timeout 5m
  gcloud run jobs update "$task" --update-env-vars "MAINTENANCE_TASK=$task"
done
```

The startup probe keeps the requests waiting until the application is ready. Without it, Cloud Run considers the instance
started as soon as the port is open and then takes the CPU away between requests, while the signing key is still being
prepared.

## 5. Schedules

The times are those of the in-app schedules, in UTC: every day at 03:00 (published in the documentation) and the first
day of the month at 02:00.

```bash
gcloud iam service-accounts create g-commerce-scheduler
export SCHEDULER_SA="g-commerce-scheduler@$PROJECT_ID.iam.gserviceaccount.com"

schedule() {
  gcloud run jobs add-iam-policy-binding "$1" --member "serviceAccount:$SCHEDULER_SA" --role roles/run.invoker
  gcloud scheduler jobs create http "$1" --location "$REGION" --schedule "$2" --time-zone Etc/UTC \
    --uri "https://run.googleapis.com/v2/projects/$PROJECT_ID/locations/$REGION/jobs/$1:run" \
    --http-method POST --oauth-service-account-email "$SCHEDULER_SA"
}
schedule reset-demo-data '0 3 * * *'
schedule rotate-keys '0 2 1 * *'
```

## 6. Deployments from GitHub Actions

GitHub Actions signs in without a stored key: Google Cloud trusts the tokens of this repository's `main` branch only, and
the account they give access to can only deploy this service and its jobs.

```bash
export REPO=gussttaav/g-commerce-springboot-api
export REPO_ID=$(gh api "repos/$REPO" --jq .id)
gcloud iam service-accounts create g-commerce-deploy
export DEPLOY_SA="g-commerce-deploy@$PROJECT_ID.iam.gserviceaccount.com"
gcloud run services add-iam-policy-binding g-commerce-api \
  --member "serviceAccount:$DEPLOY_SA" --role roles/run.developer
for task in reset-demo-data rotate-keys; do
  gcloud run jobs add-iam-policy-binding "$task" --member "serviceAccount:$DEPLOY_SA" --role roles/run.developer
done
gcloud artifacts repositories add-iam-policy-binding dockerhub --location "$REGION" \
  --member "serviceAccount:$DEPLOY_SA" --role roles/artifactregistry.reader
gcloud iam service-accounts add-iam-policy-binding "$APP_SA" \
  --member "serviceAccount:$DEPLOY_SA" --role roles/iam.serviceAccountUser

gcloud iam workload-identity-pools create github --location global
gcloud iam workload-identity-pools providers create-oidc g-commerce --location global \
  --workload-identity-pool github --issuer-uri https://token.actions.githubusercontent.com \
  --attribute-mapping 'google.subject=assertion.sub,attribute.repository=assertion.repository' \
  --attribute-condition "assertion.repository == '$REPO' && assertion.repository_id == '$REPO_ID' && assertion.ref == 'refs/heads/main'"
export POOL=$(gcloud iam workload-identity-pools describe github --location global --format 'value(name)')
gcloud iam service-accounts add-iam-policy-binding "$DEPLOY_SA" --role roles/iam.workloadIdentityUser \
  --member "principalSet://iam.googleapis.com/$POOL/attribute.repository/$REPO"

gh variable set GCP_REGION --body "$REGION"
gh variable set GCP_DEPLOY_SERVICE_ACCOUNT --body "$DEPLOY_SA"
gh variable set GCP_WORKLOAD_IDENTITY_PROVIDER --body "$POOL/providers/g-commerce"
gh variable set GCP_PROJECT_ID --body "$PROJECT_ID"
```

The workflow is skipped while `GCP_PROJECT_ID` is not set.

## 7. Checks

```bash
export URL=$(gcloud run services describe g-commerce-api --format 'value(status.url)')
curl "$URL/actuator/health"
gcloud run jobs execute reset-demo-data --wait
gcloud scheduler jobs run reset-demo-data --location "$REGION"
```

**Client IP address.** The anonymous rate limit (10 requests) must apply to each visitor, and not be avoidable with a
forged header. This must end in `429`, while a request from another network (e.g. a phone) still gets `200`:

```bash
for i in $(seq 12); do
  curl -s -o /dev/null -w '%{http_code} ' "$URL/api/products" -H "X-Forwarded-For: 192.0.2.$i"
done; echo
```

If the other network gets `429` too, every visitor shares one limit: the proxy's address isn't among Tomcat's trusted ones
(`server.tomcat.remoteip.internal-proxies`).

## 8. Moving the public address

The published address is in the documentation, the configuration and the front end. To change it:

1. Replace it with `$URL` in `src/main` (`application.yml` and the configuration metadata), `OpenApiSpecTest`,
   `docs-site/src` and `README.md`.
2. Regenerate the OpenAPI document: `./mvnw test -Dtest=OpenApiSpecTest -Dopenapi.update=true`.
3. Set the `API_URL` environment variable of the front end's Vercel project to `$URL/api` and redeploy it: the build
   writes the variable to its configuration.
4. Try the front end, and "Test Request" in the documentation.

## 9. Removing the EC2 server

Only once the checks pass and the address has moved:

1. Move or retire whatever else runs on the server: the demo of `g-commerce-thymeleaf` is at port 8444.
2. Disable the termination protection of the instance and terminate it. Stopping it isn't enough: its disk and its
   Elastic IP address are still billed.
3. Remove the address from `g-commerce.duckdns.org` and **then** release the Elastic IP. Otherwise the domain would point to
   an address that AWS can give to someone else.
4. Check that no volumes or snapshots are left, and delete the security group and the key pair if nothing else uses them.
5. Delete the `EC2_HOST`, `EC2_USER` and `EC2_SSH_KEY` secrets of the GitHub repository.
