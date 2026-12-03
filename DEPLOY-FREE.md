# Put MediVault online for free (GitHub + Render + TiDB)

| Part | Service |
|---|---|
| Code | GitHub |
| Java app and web pages | Render, free web service |
| SQL database, including uploaded files | TiDB Cloud Starter (MySQL compatible) |

Type passwords only into these websites. Never put them in the code or on GitHub.

## 1. Database (TiDB Cloud)

1. Sign up at https://tidbcloud.com and create a free **Starter** instance. Pick the region closest to you,
   and remember it. Leave the monthly spending limit at zero.
2. Open **Connect**, generate a password and note the **host**, **user** and **password**.
3. In the **SQL Editor**, run:

```sql
CREATE DATABASE medivault;
```

Your connection address is this, with your host in place of `HOST`:

```
jdbc:mysql://HOST:4000/medivault?sslMode=VERIFY_IDENTITY
```

## 2. Code (GitHub)

Create a new **private**, empty repository named `medivault` at https://github.com/new
(no README). Then run these in PowerShell, one at a time:

```powershell
cd D:\firstlight\backend
```

```powershell
git init -b main
```

```powershell
git add .
```

```powershell
git status
```

Check the list. It must **not** include `backend-storage`, `.env`, `target` or `run-demo.cmd`.

```powershell
git commit -m "MediVault"
```

Replace `YOUR-NAME` with your GitHub user name:

```powershell
git remote add origin https://github.com/YOUR-NAME/medivault.git
```

```powershell
git push -u origin main
```

## 3. Website (Render)

1. Sign up at https://render.com using your GitHub account.
2. Choose **New**, then **Blueprint**, and select the `medivault` repository. Render reads `render.yaml`.
3. Fill in the values it asks for:

| Name | Value |
|---|---|
| `DB_URL` | the `jdbc:mysql://...` address from step 1 |
| `DB_USERNAME` | TiDB user, including the part before the dot |
| `DB_PASSWORD` | TiDB password |
| `ADMIN_EMAIL` | email for your admin account |
| `ADMIN_PASSWORD` | a new password, 12 or more characters |

4. Apply, and wait for the first build. Your address looks like `https://medivault-xxxx.onrender.com`.

## 4. Check it

1. Open `/api/health` on your address. It should say the backend is running.
2. Sign in as admin. Create a patient and a doctor, then make the doctor a doctor on the **Users** page.
3. Upload a sample file with made-up details, share it, view it as the doctor and revoke it.
4. In Render choose **Manual Deploy**, then check that the uploaded file still opens.

## Presentation day

- The free site sleeps after 15 minutes without visitors. Open it a few minutes before your turn.
- Sleeping signs everyone out. Accounts and files stay in the database.
- Keep a screen recording in case the internet fails.

## Updating the site

```powershell
git add .
```

```powershell
git commit -m "Update"
```

```powershell
git push
```

## If something fails

Read the **Logs** page in Render.

| Message | Likely cause |
|---|---|
| `Access denied` | Wrong database user or password |
| `Communications link failure` | Wrong host or port in `DB_URL` |
| `Unknown database` | The `CREATE DATABASE` step was skipped |
| `Out of memory` | The free 512 MB was not enough; restart the service |
