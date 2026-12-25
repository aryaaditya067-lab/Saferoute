# Deploying SafeRoute (free)

SafeRoute has three parts, each with a free host:

| Part | Host | What it is |
|---|---|---|
| Database | **MongoDB Atlas** (M0 free cluster) | Crime reports, community reports, settings |
| Backend | **Render** (free web service, Docker) | `saferoute-backend/` (Java Spring Boot) |
| Website | **Vercel** (Hobby) | `saferoute/` (Next.js) |

The repository must be on GitHub first (`git push`).

## 1. Database: MongoDB Atlas

1. Sign up at https://www.mongodb.com/cloud/atlas and create a **free M0 cluster**. Pick AWS **Mumbai** or **Singapore**, close to the backend.
2. **Database Access** → add a database user with a password. Use letters and digits only, so it needs no escaping in the connection string.
3. **Network Access** → add `0.0.0.0/0`. Render's free services have no fixed IP address.
4. **Connect → Drivers** → copy the connection string. Put your password in it, and add the database name `saferoute` before the `?`:
   ```
   mongodb+srv://<user>:<password>@<cluster>.mongodb.net/saferoute?retryWrites=true&w=majority
   ```
   This is a secret: never commit it.

The backend creates its collections and indexes on first start.

## 2. Backend: Render

1. At https://render.com: **New → Blueprint** → choose this repository. Render reads `render.yaml`.
2. It asks for:
   - `MONGODB_URI`: the Atlas connection string from step 1.
   - `SAFEROUTE_ALLOWED_ORIGINS`: the website address from step 3, e.g. `https://saferoute.vercel.app`. Enter a placeholder for now and change it after step 3. Several addresses are separated by commas.
   - `MIMO_API_KEY`: your MiMo key, so MiMo AI reads the crime news (`SAFEROUTE_USE_MIMO` is `true` in `render.yaml`). Without a key the free keyword rules are used.
3. Render generates `SAFEROUTE_ADMIN_TOKEN` itself. Find it under the service's **Environment** tab; you need it in step 4.
4. Render also generates `SAFEROUTE_GOV_ACCESS_CODE`, the code officials use to sign in to the Government Portal (`/gov` on the website). Share it only with them. To sign everybody out, change it.
5. The first build takes 5–10 minutes. Then `https://<service>.onrender.com/api/v1/status` should show `"database":"MongoDB"`.

What the backend needs ships inside it: the city's OpenStreetMap data, locality names, NASA night lights and BBMP complaint counts. It downloads nothing at start.

Free services sleep after about 15 minutes without visitors, and the first request then takes about a minute. The schedule that collects new crime reports (every 3 hours) only runs while the service is awake.

## 3. Website: Vercel

1. At https://vercel.com: **Add New → Project** → import this repository.
2. **Root Directory**: `saferoute`. The framework is detected as Next.js.
3. **Environment Variables**: `NEXT_PUBLIC_API_BASE_URL` = `https://<service>.onrender.com` (no trailing slash).
4. Deploy. Put the website address into the backend's `SAFEROUTE_ALLOWED_ORIGINS` on Render. Saving restarts the backend.

## 4. Copy your local data to the deployed database

With SafeRoute running locally, download everything from your PC's database (the admin token is in `.saferoute-admin-token`):

```powershell
$local = (Get-Content .\.saferoute-admin-token -Raw).Trim()
Invoke-RestMethod http://localhost:8080/api/v1/admin/backup -Headers @{ "X-Admin-Token" = $local } -OutFile .\saferoute-backend\data\saferoute-backup.json
```

Then add it to the deployed backend, using the token from Render:

```powershell
Invoke-RestMethod -Method Post https://<service>.onrender.com/api/v1/admin/restore -Headers @{ "X-Admin-Token" = "<token from Render>" } -ContentType "application/json" -InFile .\saferoute-backend\data\saferoute-backup.json -TimeoutSec 600
```

The answer lists what was added for each kind of data. Running it again adds nothing twice. The backup file contains the salt used to hash reporter ids: keep it private. It sits in `saferoute-backend/data/`, which git ignores.

## Running locally instead

Nothing changes: `START SAFEROUTE.bat` uses the built-in database in `saferoute-backend\data\saferoute-db.mv`. To use Atlas locally as well, put `MONGODB_URI=...` into `saferoute-backend\.env`.

## Other hosts

The backend is a plain Docker image (`saferoute-backend/Dockerfile`), so Koyeb, Railway, Fly.io, Google Cloud Run or a VPS work the same way. Set `MONGODB_URI`, `SAFEROUTE_ADMIN_TOKEN`, `SAFEROUTE_GOV_ACCESS_CODE` and `SAFEROUTE_ALLOWED_ORIGINS`. The app listens on `$PORT`, or 8080 if it isn't set.

Without `MONGODB_URI`, the backend falls back to its built-in database. That works, but on hosts without a persistent disk (like Render's free plan) the data is lost at every restart.

## Data sources and licences

- **OpenStreetMap** data (roads, places, police stations, hospitals, localities): © OpenStreetMap contributors, [ODbL](https://opendatacommons.org/licenses/odbl/).
- **NASA Black Marble** night lights (VNP46A4): NASA, free to use with attribution.
- **BBMP citizen grievances**: compiled by [github.com/Vonter/bbmp-citizen-grievances](https://github.com/Vonter/bbmp-citizen-grievances) (ODbL). Ward maps: datameet Municipal_Spatial_Data (CC BY-SA 2.5 IN).
- **Crime reports**: news articles found through GDELT and Google News. Every report links to its article.
