param(
    [string]$AppVersion = "",
    [switch]$Zip,
    [switch]$SkipInstaller
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $ScriptDir
if (-not $AppVersion) { $AppVersion = (Get-Content (Join-Path $ScriptDir "VERSION") -Raw).Trim() }

$AppName = "MaraFlow"
$MainClass = "cz.maramat.Main"
$JarName = "Maraflow-1.0-SNAPSHOT.jar"
$IconPath = Join-Path $ScriptDir "src\main\resources\icons\MaraFlow.ico"
$NsiScript = Join-Path $ScriptDir "packaging\windows\installer.nsi"
$DistDir = Join-Path $ScriptDir "dist\win"
$InputDir = Join-Path $ScriptDir "target\jpackage-input"
$RuntimeDir = Join-Path $ScriptDir "target\jlink-runtime"
$Modules = "java.base,java.desktop,java.logging,java.net.http,jdk.crypto.ec"

$MvnCmd = Get-Command mvn -ErrorAction SilentlyContinue
if (-not $MvnCmd) {
    $Candidates = @(
        "$env:LOCALAPPDATA\Programs\IntelliJ IDEA Ultimate\plugins\maven\lib\maven3\bin\mvn.cmd",
        "$env:ProgramFiles\JetBrains\IntelliJ IDEA*\plugins\maven\lib\maven3\bin\mvn.cmd"
    )
    foreach ($Pattern in $Candidates) {
        $Found = Get-ChildItem -Path $Pattern -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($Found) { $MvnCmd = $Found.FullName; break }
    }
} else {
    $MvnCmd = $MvnCmd.Source
}
if (-not $MvnCmd) {
    throw "Maven (mvn) not found on PATH or in IntelliJ IDEA."
}

Write-Host "==> 1/4: Building shaded JAR with Maven..."
& $MvnCmd clean package -DskipTests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if (Test-Path $InputDir) { Remove-Item -Recurse -Force $InputDir }
New-Item -ItemType Directory -Force -Path $InputDir | Out-Null
Copy-Item (Join-Path $ScriptDir "target\$JarName") $InputDir

Write-Host "==> 2/4: Creating minimal JRE with jlink ($Modules)..."
if (Test-Path $RuntimeDir) { Remove-Item -Recurse -Force $RuntimeDir }
& jlink `
  --add-modules $Modules `
  --strip-debug `
  --no-man-pages `
  --no-header-files `
  --compress=zip-6 `
  --output $RuntimeDir
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# Remove unused CLI tools from embedded runtime to keep size minimal
Remove-Item -Force -ErrorAction SilentlyContinue (Join-Path $RuntimeDir "bin\keytool.exe")

Write-Host "==> 3/4: Packaging $AppName.exe app-image with jpackage..."
$AppOutDir = Join-Path $DistDir $AppName
if (Test-Path $AppOutDir) { Remove-Item -Recurse -Force $AppOutDir }
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

& jpackage `
  --type app-image `
  --name $AppName `
  --app-version $AppVersion `
  --vendor "Maramat" `
  --input $InputDir `
  --main-jar $JarName `
  --main-class $MainClass `
  --runtime-image $RuntimeDir `
  --icon $IconPath `
  --dest $DistDir
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$DfuSrcDir = Join-Path $ScriptDir "packaging\dfu-util"
$DfuDstDir = Join-Path $AppOutDir "app\dfu-util"
New-Item -ItemType Directory -Force -Path $DfuDstDir | Out-Null
Copy-Item (Join-Path $DfuSrcDir "windows\dfu-util.exe") $DfuDstDir
Copy-Item (Join-Path $DfuSrcDir "SOURCES.md") $DfuDstDir
Copy-Item -Recurse (Join-Path $DfuSrcDir "licenses") $DfuDstDir

if (-not $SkipInstaller) {
    $MakensisCmd = Get-Command makensis -ErrorAction SilentlyContinue
    if (-not $MakensisCmd) {
        $NsisCandidates = @(
            "${env:ProgramFiles(x86)}\NSIS\makensis.exe",
            "$env:ProgramFiles\NSIS\makensis.exe"
        )
        foreach ($Candidate in $NsisCandidates) {
            if (Test-Path $Candidate) { $MakensisCmd = $Candidate; break }
        }
    } else {
        $MakensisCmd = $MakensisCmd.Source
    }

    if (-not $MakensisCmd) {
        throw "NSIS (makensis.exe) not found. Install NSIS or pass -SkipInstaller."
    }

    Write-Host "==> 4/4: Building NSIS installer with makensis..."
    $SetupExe = Join-Path $DistDir "$AppName-$AppVersion-Setup.exe"
    if (Test-Path $SetupExe) { Remove-Item -Force $SetupExe }

    & $MakensisCmd `
      "/DAPP_NAME=$AppName" `
      "/DAPP_VERSION=$AppVersion" `
      "/DSOURCE_DIR=$AppOutDir" `
      "/DICON_FILE=$IconPath" `
      "/DOUT_FILE=$SetupExe" `
      $NsiScript
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    Write-Host "Installer: $SetupExe"
}

if ($Zip) {
    Write-Host "==> Creating portable Windows distribution ZIP..."
    $ZipPath = Join-Path $DistDir "$AppName-$AppVersion-Windows-x64.zip"
    if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }
    Compress-Archive -Path $AppOutDir -DestinationPath $ZipPath -CompressionLevel Optimal
    Write-Host "ZIP: $ZipPath"
}

Write-Host "=========================================================="
Write-Host "SUCCESS! Windows build completed:"
Write-Host "  App-image: $AppOutDir\$AppName.exe"
if (-not $SkipInstaller) {
    Write-Host "  Installer: $DistDir\$AppName-$AppVersion-Setup.exe"
}
Write-Host "=========================================================="
