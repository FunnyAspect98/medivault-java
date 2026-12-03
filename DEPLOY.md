# Deploying MediVault

The Java app serves both the web pages and the API, so there is one thing to deploy, plus MySQL.

## Run on your own computer

Needs JDK 25, Maven and a running MySQL 8.

```powershell
cd D:\firstlight\backend
```

```powershell
$env:JAVA_HOME="C:\Program Files\Java\jdk-25.0.3"
```

```powershell
$env:DB_USERNAME="your-mysql-username"
```

```powershell
$env:DB_PASSWORD="your-mysql-password"
```

```powershell
mvn spring-boot:run
```

Open http://localhost:8080. If another program is using port 8080, set `$env:PORT="8085"` first.

To create an administrator, also set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (12 or more characters)
before starting. The administrator approves doctors on the **Users** page.

For free hosting without your own server, see [DEPLOY-FREE.md](DEPLOY-FREE.md).

## Put it online (Linux server with Docker)

1. Get a server (any provider's small Linux virtual machine with 2 GB of memory) and a domain name.
2. Point the domain's DNS record at the server's IP address and open ports 80 and 443.
3. Install Docker, then copy this `backend` folder to the server. Leave out `target` and `backend-storage`.
4. Copy `.env.example` to `.env` and fill in every value.
5. Run `docker compose up -d --build`.
6. Open `https://your-domain`, sign in as the administrator and change the password.

## Settings

| Variable | Purpose | Default |
|---|---|---|
| `DB_URL` | JDBC address of MySQL | local `medivault` database |
| `DB_USERNAME`, `DB_PASSWORD` | Database login | required |
| `PORT` | Web port | `8080` |
| `STORAGE_DIR` | Folder for uploaded files | `backend-storage` |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Creates the first administrator | none |
| `COOKIE_SECURE` | Set `true` behind HTTPS | `false` |

## Backups

Uploaded files are stored in the database, so back up the database. Files uploaded by an earlier
version are still read from `STORAGE_DIR`; keep that folder if you have any.

## Before storing real patient data

This is a student-level project. It does not yet encrypt stored files, verify email addresses,
reset forgotten passwords or scan uploads for malware, and it has had no security audit or
legal (DPDP) review. Use made-up data for demonstrations.
