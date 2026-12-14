param(
  [string]$Sdk = $env:ANDROID_HOME,
  [string]$Jdk = $env:JAVA_HOME,
  [string]$Keystore,
  [string]$Alias = "yueji"
)
$ErrorActionPreference='Stop'
function Invoke-BuildStep([string]$Program, [string[]]$Parameters) {
    & $Program @Parameters
    if ($LASTEXITCODE -ne 0) { throw "Failed: $Program ($LASTEXITCODE)" }
}
Push-Location $PSScriptRoot
try {
    $env:JAVA_HOME=$Jdk
    $env:PATH="$Jdk\bin;$env:PATH"
    $bt=Join-Path $Sdk 'build-tools\35.0.0'
    $android=Join-Path $Sdk 'platforms\android-35\android.jar'
    $src="app/src/main"
    $dir="out/"+[Guid]::NewGuid().ToString('N')
    New-Item -ItemType Directory -Path "$dir/classes","$dir/dex" | Out-Null
    # Package PDFBox and its resources locally. No network during statement parsing.
    $pdf='out/pdfbox-android-2.0.27.0.aar'
    if (!(Test-Path -LiteralPath $pdf)) {
        Invoke-WebRequest 'https://repo.maven.apache.org/maven2/com/tom-roush/pdfbox-android/2.0.27.0/pdfbox-android-2.0.27.0.aar' -OutFile $pdf
    }
    if ((Get-FileHash -LiteralPath $pdf).Hash -ne '30277F879CFD571DB2A137582C95516A0D4EA6778E945519BC58CA93D57D88C7') {throw 'Invalid PDFBox artifact'}
    [IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path $pdf).Path,"$PWD/$dir/pdf")
    $pdfJar="$dir/pdf/classes.jar"
    Invoke-BuildStep "$bt/aapt2.exe" @('compile','--dir',"$src/res",'-o',"$dir/res.zip")
    Invoke-BuildStep "$bt/aapt2.exe" @('link','-o',"$dir/raw.apk",'-I',$android,'--manifest',"$src/AndroidManifest.xml",'-A',"$src/assets","$dir/res.zip")
    $sources = (Get-ChildItem -LiteralPath "$src/java/io/github/ankissa/yueji" -Filter '*.java').FullName
    Invoke-BuildStep "javac.exe" (@('-encoding','UTF-8','--release','8','-classpath',"$android;$pdfJar",'-sourcepath',"$src/java",'-d',"$dir/classes") + $sources)
    Invoke-BuildStep "jar.exe" @('cf',"$dir/code.jar",'-C',"$dir/classes",'.')
    Invoke-BuildStep "java.exe" @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--release','--lib',$android,'--min-api','26','--output',"$dir/dex","$dir/code.jar",$pdfJar)
    # Windows aapt2 can put backslashes into nested asset names. jar uses ZIP paths.
    Invoke-BuildStep "jar.exe" @('uf',"$dir/raw.apk",'-C',"$dir/dex",'classes.dex','-C',"$dir/pdf",'assets')
    $entries=& jar.exe tf "$dir/raw.apk"
    if ($entries -notcontains 'assets/com/tom_roush/fontbox/resources/cmap/Adobe-GB1-UCS2' -or $entries -notcontains 'assets/bills.js') {throw 'Missing billing assets'}
    Invoke-BuildStep "$bt/zipalign.exe" @('-f','-p','4',"$dir/raw.apk","$dir/aligned.apk")
    if (!$Keystore) {
        $Keystore="out/debug.p12"
        $env:YUEJI_STORE_PASS='android'
        $Alias='debug'
        if (!(Test-Path $Keystore)) {
            Invoke-BuildStep "keytool.exe" @('-genkeypair','-alias',$Alias,'-keystore',$Keystore,'-storepass:env','YUEJI_STORE_PASS','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Android Debug')
        }
        $apk="out/Yueji-debug.apk"
    } else {
        if (!$env:YUEJI_STORE_PASS) {throw 'Set YUEJI_STORE_PASS for signing'}
        $version=([xml](Get-Content -Raw -LiteralPath "$src/AndroidManifest.xml")).manifest.versionName
        $apk="out/Yueji-$version.apk"
    }
    Invoke-BuildStep "java.exe" @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$Keystore,'--ks-key-alias',$Alias,'--ks-pass','env:YUEJI_STORE_PASS','--v4-signing-enabled','false','--out',$apk,"$dir/aligned.apk")
    Invoke-BuildStep "java.exe" @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose','--print-certs',$apk)
    Invoke-BuildStep "$bt/zipalign.exe" @('-c','4',$apk)
    Get-FileHash -LiteralPath $apk
} finally {
    Pop-Location
}
