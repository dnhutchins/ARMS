# Secrets

Docker Swarm reads one file per secret from this directory. The files are **not** in git.
`./init_secrets.sh` creates any that are missing, with random values, and never changes
one that exists. `redeploy_with_grace.sh` runs it for you.

| File | Used as | Notes |
|---|---|---|
| `db_username.txt` | PostgreSQL user | Fixed when the database volume is first created |
| `db_password.txt` | PostgreSQL password | Fixed when the database volume is first created |
| `jwt_secret.txt` | `ARMS_JWT_SECRET` | Signs API tokens; at least 32 bytes |
| `intercept_token.txt` | `ARMS_INTERCEPT_TOKEN` | Give this to each IdP that calls the Intercept Check |
| `admin_password.txt` | `ARMS_ADMIN_PASSWORD` | Password of the `admin` account, used once, when the user table is empty |
| `cors_origins.txt` | `ARMS_CORS_ORIGINS` | Comma-separated origins |
| `saml_sp_key.txt`, `saml_sp_cert.txt` | SAML sign-in | ARMS's own key and self-signed certificate (PEM). Signs sign-in requests and decrypts assertions. Identity providers hold the certificate, so replacing the pair means re-registering ARMS with each of them |

The values that used to be committed here (`arms_dev_2026`, `jwt-secret-change-me-in-production`,
`dev-intercept-token-change-me`) are public. The container refuses to start in the `prod`
profile with any of them.
