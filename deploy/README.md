<img src="../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../docs/assets/icons/cloud.svg" width="28" height="28" alt="">&nbsp;Deploying brightforth-wallet-service

![Docker image](https://img.shields.io/badge/Docker-image-2563EB?labelColor=101014) ![Render blueprint](https://img.shields.io/badge/Render-blueprint-4B4B57?labelColor=101014) ![Fly.io config](https://img.shields.io/badge/Fly.io-config-4B4B57?labelColor=101014) ![Railway config](https://img.shields.io/badge/Railway-config-4B4B57?labelColor=101014) ![Coolify compose](https://img.shields.io/badge/Coolify-compose-4B4B57?labelColor=101014)

<img src="../docs/assets/divider.svg" width="100%" alt="">

All options build the `Dockerfile` in the repository root. Set the variables from `env/production.env.example` on the platform, and use a MongoDB that runs as a replica set (Atlas does).

| Platform | File | How |
|---|---|---|
| Render | `render.yaml` | New Blueprint, set the blueprint path to `deploy/render.yaml`, then add the remaining variables |
| Fly.io | `fly.toml` | From the repository root: `fly deploy -c deploy/fly.toml` |
| Railway | `railway.json` | Point the service's config file path at `deploy/railway.json` |
| Coolify or a VPS | `docker-compose.coolify.yml` | Copy `env/production.env.example` to `env/production.env`, fill it in, then `docker compose -f deploy/docker-compose.coolify.yml up -d --build` |

These files are a starting point and have not been run against the platforms yet.

Before going live: use new secrets (not the ones from your laptop), set `CORS_ALLOWED_ORIGINS` and `FRONTEND_URL` to your real frontend, set `PUBLIC_URL` to the address providers can reach, keep `CONSOLE_ENABLED=false`, and never expose `/internal/**` to the internet.
