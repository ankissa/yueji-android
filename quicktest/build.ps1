param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME,
    [string]$TestKeyDir = 'out/quicktest'
)
$ErrorActionPreference = 'Stop'
function Invoke-ProbeStep([string]$Program, [string[]]$Parameters) {
    & $Program @Parameters
    if ($LASTEXITCODE -ne 0) { throw "$Program failed ($LASTEXITCODE)" }
}
function Get-ProbeArtifact([string]$Name,[string]$Url,[string]$Hash) {
    $path = "out/ocr/$Name"
    if (!(Test-Path -LiteralPath $path)) { Invoke-WebRequest -Uri $Url -OutFile $path }
    if ((Get-FileHash -LiteralPath $path).Hash -ne $Hash) { throw "Invalid OCR artifact: $Name" }
}
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $bt = Join-Path $Sdk 'build-tools/35.0.0'
    $android = Join-Path $Sdk 'platforms/android-35/android.jar'
    $dir = 'out/quicktest/' + [Guid]::NewGuid().ToString('N')
    New-Item -Type Directory -Path "$dir/classes","$dir/dex","$dir/generated","$dir/tests" | Out-Null
    $payment = 'app/src/main/java/io/github/ankissa/yueji/Payment.java'
    Invoke-ProbeStep "$Jdk/bin/javac.exe" @('--release','8','-encoding','UTF-8','-d',"$dir/tests",$payment,'quicktest/src/ProbeResult.java','quicktest/src/Draft.java','quicktest/src/PaymentView.java','quicktest/src/WechatTransfer.java','quicktest/src/WechatOcr.java','quicktest/tests/ProbeTest.java')
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-ea','-cp',"$dir/tests",'io.github.ankissa.yueji.ProbeTest')
    New-Item -ItemType Directory -Path 'out/ocr',"$dir/ocr/assets/tessdata" -Force | Out-Null
    Get-ProbeArtifact tess.aar 'https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar' 'BCE5D6413A1A5AE3D7240033FBBC851BA3217D0A08D9769400E17A077F42CB2A'
    $models='https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0'
    Get-ProbeArtifact chi_sim.traineddata "$models/chi_sim.traineddata" 'A5FCB6F0DB1E1D6D8522F39DB4E848F05984669172E584E8D76B6B3141E1F730'
    Get-ProbeArtifact eng.traineddata "$models/eng.traineddata" '7D4322BD2A7749724879683FC3912CB542F19906C83BCC1A52132556427170B2'
    [IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path 'out/ocr/tess.aar').Path,"$PWD/$dir/tess")
    $ocrJar="$dir/tess/classes.jar"
    Copy-Item -LiteralPath "$dir/tess/jni" -Destination "$dir/ocr/lib" -Recurse
    Copy-Item -LiteralPath 'out/ocr/chi_sim.traineddata','out/ocr/eng.traineddata' -Destination "$dir/ocr/assets/tessdata"
    Copy-Item -LiteralPath 'app/src/main/assets/OCR-NOTICES.txt','app/src/main/assets/Apache-2.0.txt' -Destination "$dir/ocr/assets"
    Invoke-ProbeStep "$bt/aapt2.exe" @('compile','--dir','quicktest/res','-o',"$dir/res.zip")
    Invoke-ProbeStep "$bt/aapt2.exe" @('link','-o',"$dir/raw.apk",'-I',$android,'--manifest','quicktest/AndroidManifest.xml','--java',"$dir/generated","$dir/res.zip")
    $sources = (Get-ChildItem -Path 'quicktest/src',"$dir/generated" -Recurse -Filter '*.java').FullName
    Invoke-ProbeStep "$Jdk/bin/javac.exe" (@('--release','8','-encoding','UTF-8','-classpath',"$android;$ocrJar",'-d',"$dir/classes",$payment) + $sources)
    Invoke-ProbeStep "$Jdk/bin/jar.exe" @('cf',"$dir/code.jar",'-C',"$dir/classes",'.')
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--release','--lib',$android,'--min-api','26','--output',"$dir/dex","$dir/code.jar",$ocrJar)
    Invoke-ProbeStep "$Jdk/bin/jar.exe" @('uf',"$dir/raw.apk",'-C',"$dir/dex",'classes.dex','-C',"$dir/ocr",'assets','-C',"$dir/ocr",'lib')
    $entries=& "$Jdk/bin/jar.exe" tf "$dir/raw.apk"
    foreach ($abi in 'arm64-v8a','armeabi-v7a','x86','x86_64') {
        foreach ($lib in 'jpeg','pngx','leptonica','tesseract') {
            if ($entries -notcontains "lib/$abi/lib$lib.so") {throw "Missing OCR library: $abi/$lib"}
        }
    }
    if ($entries -notcontains 'assets/tessdata/chi_sim.traineddata' -or $entries -notcontains 'assets/tessdata/eng.traineddata') {throw 'Missing OCR models'}
    Invoke-ProbeStep "$bt/zipalign.exe" @('-f','-P','16','4',"$dir/raw.apk","$dir/aligned.apk")
    # Dedicated local test key. Never use monthly ledger release credentials.
    $key = Join-Path $TestKeyDir 'probe.p12'
    $pass = Join-Path $TestKeyDir 'probe.env'
    if (!(Test-Path -LiteralPath $key)) {
        if ($TestKeyDir -ne 'out/quicktest' -or (Test-Path -LiteralPath $pass)) {throw 'Missing test keystore'}
        [IO.File]::WriteAllText((Join-Path $PWD $pass),[Guid]::NewGuid().ToString('N'))
        Invoke-ProbeStep "$Jdk/bin/keytool.exe" @('-genkeypair','-alias','probe','-keystore',$key,'-storepass:file',$pass,'-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Yueji QuickTest Only')
    }
    $apk = 'out/Yueji-QuickTest-0.5.0.apk'
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$key,'--ks-key-alias','probe','--ks-pass',"file:$pass",'--v4-signing-enabled','false','--out',$apk,"$dir/aligned.apk")
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose','--print-certs',$apk)
    Invoke-ProbeStep "$bt/zipalign.exe" @('-c','-P','16','4',$apk)
    $manifest = (& "$bt/aapt2.exe" dump badging $apk) -join [Environment]::NewLine
    if ($LASTEXITCODE -ne 0 -or !$manifest.Contains("package: name='io.github.ankissa.yueji.quicktest' versionCode='9' versionName='0.5.0'") -or $manifest.Contains('uses-permission:')) {
        throw 'Unexpected QuickTest package, version or permissions'
    }
    Get-FileHash -LiteralPath $apk -Algorithm SHA256
} finally {
    Pop-Location
}
