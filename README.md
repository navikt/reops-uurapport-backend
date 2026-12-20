# accessibility-reporting-tool

App for rapportering av tilgjengelighet fra team på Nav sine sider. For api docs se /static/openapi

## Utvikling
### Forutsetninger
- Java 25 er installert (Gradle bruker toolchain 25; prosjektet kompileres til Java 21)
- docker er installert og kjører
- docker-compose er installert

### Bygge prosjektet
```
./gradlew build
```

### Could not find a valid Docker environment når du prøver å kjøre tester på mac (med colima)
1. `sudo ln -s $HOME/.docker/run/docker.sock /var/run/docker.sock
2. `colima stop`
3. `colima start --network-address`
4. Sett `ADMIN_GROUP=test_admin` i miljøet når du kjører lokale tester slik at admin-endepunktene fungerer i testene.
5. Logg alle innkommende HTTP-kall ved å sette `CALL_LOGGING_LEVEL=DEBUG` hvis du trenger ekstra feilsøking.

Default verdi på dev-logging er DEBUG, kan endres i [logback-dev.xml](app/src/main/resources/logback-dev.xml)

### Kjøre appen lokalt

1. start avhengigheter:
   ```
   docker-compose up
   ```
   Dette starter:
   - postgres database (port 5432)
   - mock oauth2 server (port 8080)

2. bygg appen med `./gradlew installDist`, og start appen med `SKIP_AUTH=true` (hopper over JWT-validering og injiserer en mock-bruker — kun gyldig sammen med `ENV=local`, appen nekter å starte ellers):
   ```
   SKIP_AUTH=true CORS_ALLOWED_ORIGIN=* DB_HOST=localhost DB_PORT=5432 DB_DATABASE=a11y DB_USERNAME=postgres DB_PASSWORD=a11y ADMIN_GROUP=test_admin ADMINS=carl@good.morning AZURE_APP_CLIENT_ID=a11y AZURE_APP_WELL_KNOWN_URL=http://localhost:8080/issueissue/.well-known/openid-configuration PORT=8787 ENV=local build/install/uurapport-backend/bin/uurapport-backend
   ```

   Rolle styres med `SKIP_AUTH_ROLE`:
   - ikke satt / `admin` – administrator (`dev@localhost`)
   - `user` – vanlig bruker (`dev-user@localhost`), uten admin-gruppe. Legg til `SKIP_AUTH_ROLE=user` foran kommandoen over og start på nytt for å bytte.

   **Testdata:** kjør `scripts/seed-local.sh` mens backend kjører som admin. Det oppretter «Lokalt team» (der vanlig bruker er medlem) og «Andre team» (der vanlig bruker ikke er medlem), fire rapporter og én arkivert rapport. Start deretter på nytt med `SKIP_AUTH_ROLE=user` for å se de samme dataene som vanlig bruker.

3. API-et er tilgjengelig på `http://localhost:8787` — klart til å brukes fra frontend (`pnpm dev` i [reops-uurapport-frontend](../reops-uurapport-frontend))

4. optional, test api-et direkte med token fra mock oauth2 (krever at appen kjøres UTEN `SKIP_AUTH`):
   ```
   curl -X POST http://localhost:8080/issueissue/token \
     -H 'Content-Type: application/x-www-form-urlencoded' \
     -d 'grant_type=client_credentials' \
     -d 'client_id=a11y' \
     -d 'client_secret=ignored' \
     -d 'scope=a11y'

   curl http://localhost:8787/api/teams \
     -H "Authorization: Bearer <ditt-token>"
   ```

#### Example miljøvariabler for lokal kjøring
```
SKIP_AUTH=true;ADMIN_GROUP=test_admin;ADMINS=carl@good.morning;AZURE_APP_CLIENT_ID=a11y;AZURE_APP_WELL_KNOWN_URL=http://localhost:8080/issueissue/.well-known/openid-configuration;CALL_LOGGING_LEVEL=DEBUG;CORS_ALLOWED_ORIGIN=*;DB_DATABASE=a11y;DB_HOST=localhost;DB_PASSWORD=a11y;DB_PORT=5432;DB_USERNAME=postgres;ENV=local;PORT=8787
```

### Oppdatere apidocs
Apiet er beskrevet i filen [documentation.yaml](app/src/main/resources/static/openapi/documentation.yaml)
Du kan oppdatere manuelt eller bruke en plugin (f.eks openapi generator for ktor i intellij)

## Deployments

The workflows call shared workflows in [navikt/reops-workflows](https://github.com/navikt/reops-workflows).
Dev is this app's test environment, so any branch can be deployed there, and releases go straight to prod.

| Workflow | Trigger | Behaviour |
|---|---|---|
| `CI` | Pull requests | Build and test. |
| `Release` | Push to `main` | CI, build the image, deploy it to prod, and tag the commit as `release-*` with the image reference as tag message. |
| `Refresh` | Daily at 03:12 UTC, or manually | Rebuild the newest `release-*` tag with fresh base images and no build cache, and deploy it to prod. Creates no tag. Does nothing until the first release. |
| `Roll back` | Manually, with a `release-*` tag | Deploy the image recorded in the tag to prod, and create a new release tag so refresh keeps the rolled-back code. |
| `Deploy to dev` | Manually, choose the branch in "Use workflow from" | CI, build and deploy to dev. |

Release, refresh and rollback share one concurrency group, so they run one at a time in order and are never
cancelled. A rollback lasts until the next merge to `main`, so revert the change in `main` as well.
