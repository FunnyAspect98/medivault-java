# MediVault

A website to store medical documents and share them with a doctor.

## Features

- Register, log in and change password
- Upload PDF, JPG or PNG files (up to 10 MB)
- Search, edit, download and delete documents
- Share a document with a doctor, with an end date, and revoke it any time
- Activity history of who opened your documents
- Admin page to manage roles
- Doctor Portal: doctor registration and login, shared patient records, notifications
- Patients grant, review and revoke doctor access (view only, or view and download)
- No JavaScript: every page is made on the server

## Built with

| Part | Technology |
|---|---|
| Frontend | HTML, CSS |
| Backend | Java 25, Spring Boot, Thymeleaf |
| Database | SQL: MySQL (TiDB Cloud when online) |

## Run on your computer

You need Java 25, Maven and MySQL 8.

```powershell
$env:DB_USERNAME="your-mysql-username"
```

```powershell
$env:DB_PASSWORD="your-mysql-password"
```

```powershell
mvn spring-boot:run
```

Then open http://localhost:8080. If that port is busy, set `$env:PORT="8085"` first.

To create an admin account, set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (12 or more characters)
before starting.

The demo accounts `patient@demo.test` and `doctor@demo.test` are created at startup. Their password is in
`application.properties`.

## Test

```powershell
mvn test
```

## Put it online

See [HOSTING.md](HOSTING.md).

## Folders

| Path | Contents |
|---|---|
| `src/main/java` | Java backend |
| `src/main/resources/templates` | HTML pages |
| `src/main/resources/static` | CSS and logo |
| `src/main/resources/schema.sql` | SQL tables |
| `src/test` | Tests |

## Limitations

This is a college project. Files are not encrypted and there is no password reset,
so do not store real medical records in it.
