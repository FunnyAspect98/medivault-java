param(
    [string]$ApiBaseUrl = "http://localhost:8080",
    [string]$PatientEmail = "medivault.patient.test@example.com",
    [string]$DoctorEmail = "medivault.doctor.test@example.com"
)

$ErrorActionPreference = "Stop"
if ($env:MEDIVAULT_ENV -ne "development" -or $ApiBaseUrl -notmatch "^https?://localhost(:\d+)?$") {
    throw "This script is development-only. Set MEDIVAULT_ENV=development and use a localhost API URL."
}

function Read-AccountPassword([string]$label) {
    $secure = Read-Host "$label password (at least 8 characters)" -AsSecureString
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}

function Register-Account([string]$email, [string]$name, [string]$password) {
    $body = @{ name = $name; email = $email; password = $password } | ConvertTo-Json
    try {
        Invoke-RestMethod -Method Post -Uri "$ApiBaseUrl/api/auth/register" -ContentType "application/json" -Body $body | Out-Null
        Write-Host "Created: $email"
    } catch {
        if ($_.Exception.Response.StatusCode.value__ -eq 409) {
            Write-Host "Already exists; not changed: $email"
        } else {
            throw
        }
    }
}

$patientPassword = Read-AccountPassword "Patient"
$doctorPassword = Read-AccountPassword "Doctor"
Register-Account $PatientEmail "MediVault Test Patient" $patientPassword
Register-Account $DoctorEmail "MediVault Test Doctor" $doctorPassword

if (-not $env:DB_USERNAME) {
    throw "Set DB_USERNAME before running the role update."
}
Write-Host "Run this non-destructive SQL with your own MySQL password to assign the doctor role:"
Write-Host "UPDATE users SET role = 'DOCTOR' WHERE email = '$DoctorEmail';"
Write-Host "mysql -u $env:DB_USERNAME -p medivault"
