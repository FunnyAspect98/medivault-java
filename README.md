# MediVault Backend

Java (Spring Boot) application with a MySQL database. It serves the HTML, CSS and JavaScript
frontend from `src/main/resources/static`, so running the backend runs the whole app at
`http://localhost:8080`. See [DEPLOY.md](DEPLOY.md) to put it online. The older React frontend in
the parent folder is no longer needed.

## Prerequisites

- Java 25
- Maven 3.9 or newer
- MySQL Server 8 or newer

## Local database configuration

Create a local MySQL database named `medivault` with your own MySQL credentials:

```powershell
mysql -u YOUR_MYSQL_USERNAME -p -e "CREATE DATABASE IF NOT EXISTS medivault;"
```

The command prompts for the password without putting it in shell history. Then
provide the same credentials through environment variables before starting the backend:

```powershell
$env:DB_USERNAME="your-mysql-username"
$env:DB_PASSWORD="your-mysql-password"
```

The active MySQL instance listens on port `3306`, so the backend connects to
`jdbc:mysql://localhost:3306/medivault` and uses
`spring.jpa.hibernate.ddl-auto=update` for local table creation. Do not commit
credentials or add them to source files.

## Run the backend

From the repository root:

```powershell
cd backend
mvn spring-boot:run
```

The backend starts on `http://localhost:8080`.

Check its status:

```powershell
curl http://localhost:8080/api/health
```

Expected response:

```text
MediVault backend is running
```

## Test and package

```powershell
mvn test
mvn clean package
```

The packaged JAR is written to `backend/target/`.

## Structure

- `src/main/java/com/medivault/backend/MediVaultApplication.java` - Spring Boot entry point
- `src/main/java/com/medivault/backend/HealthController.java` - health endpoint
- `src/main/java/com/medivault/backend/WebConfig.java` - CORS for the local Vite frontend
- `src/test/.../HealthControllerTest.java` - health endpoint test
- `pom.xml` - Maven project and minimal dependencies

The backend provides session-based registration and login under `/api/auth`,
plus authenticated document APIs under `/api/documents`. Uploaded bytes and
document metadata are both stored in the SQL database. Files are validated as PDF, JPG, or PNG and limited to
10 MB. Document access is scoped to the signed-in user's session.

Patient consent sharing is available under `/api/shares`: a patient can share
one document with an existing user whose role is `DOCTOR`, optionally provide
an ISO-8601 expiration timestamp, and revoke the share later. Shared downloads
are recipient-scoped and share/revoke/download actions are written to the
`audit_logs` table. Existing users without a stored role are treated as
`PATIENT`; role assignment is available only through the administrator-only
endpoint documented below.
For local testing, promote a known account using your own MySQL client:

```sql
UPDATE users SET role = 'DOCTOR' WHERE email = 'doctor@example.com';
```

This is an additive sharing/RBAC slice, not a claim of full FHIR
interoperability or legal DPDP compliance. Those require additional contracts,
privacy review, and validation.

## FHIR subset

The backend exposes an authenticated, data-backed FHIR R4-shaped subset:

- `GET /api/fhir/Patient/{id}` - the signed-in patient’s mapped Patient resource.
- `GET /api/fhir/DocumentReference/{id}` - an owned or actively shared document.
- `GET /api/fhir/Binary/{id}` - the corresponding protected file bytes.

Identifiers are stable MediVault IDs. This is not full HL7 FHIR conformance;
profiles, terminology validation, consent exports, and a complete capability
statement are outside this implementation.

Administrators can review audit entries with `GET /api/admin/audit` and change
roles with `PATCH /api/admin/users/{id}/role`. Both endpoints require the
`ADMINISTRATOR` role. Audit records have no update or delete API.

To run the focused authentication and document tests:

```powershell
mvn "-Dtest=AuthControllerTest,DocumentControllerTest,SharingControllerTest" test
```

## Local sharing test accounts

The development-only helper registers two accounts through the normal
registration API, so passwords are BCrypt-hashed by the backend. It never
overwrites an existing account and refuses non-local URLs:

```powershell
cd D:\firstlight\backend
$env:MEDIVAULT_ENV="development"
$env:DB_USERNAME="your_mysql_username"
.\scripts\prepare-test-accounts.ps1
```

It prompts for both passwords and uses these local-only email addresses:

- `medivault.patient.test@example.com`
- `medivault.doctor.test@example.com`

After it completes, run the printed `UPDATE users ... SET role = 'DOCTOR'`
statement in MySQL. The script does not create an administrator or change
existing users.
