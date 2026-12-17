param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
function Invoke-ProbeStep([string]$Program, [string[]]$Parameters) {
    & $Program @Parameters
    if ($LASTEXITCODE -ne 0) { throw "$Program failed ($LASTEXITCODE)" }
}
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $bt = Join-Path $Sdk 'build-tools/35.0.0'
    $android = Join-Path $Sdk 'platforms/android-35/android.jar'
    $dir = 'out/quicktest/' + [Guid]::NewGuid().ToString('N')
    New-Item -Type Directory -Path "$dir/classes","$dir/dex","$dir/generated","$dir/tests" | Out-Null
    $payment = 'app/src/main/java/io/github/ankissa/yueji/Payment.java'
    Invoke-ProbeStep "$Jdk/bin/javac.exe" @('--release','8','-encoding','UTF-8','-d',"$dir/tests",$payment,'quicktest/src/ProbeResult.java','quicktest/src/PaymentView.java','quicktest/tests/ProbeTest.java')
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-ea','-cp',"$dir/tests",'io.github.ankissa.yueji.ProbeTest')
    Invoke-ProbeStep "$bt/aapt2.exe" @('compile','--dir','quicktest/res','-o',"$dir/res.zip")
    Invoke-ProbeStep "$bt/aapt2.exe" @('link','-o',"$dir/raw.apk",'-I',$android,'--manifest','quicktest/AndroidManifest.xml','--java',"$dir/generated","$dir/res.zip")
    $sources = (Get-ChildItem -Path 'quicktest/src',"$dir/generated" -Recurse -Filter '*.java').FullName
    Invoke-ProbeStep "$Jdk/bin/javac.exe" (@('--release','8','-encoding','UTF-8','-classpath',$android,'-d',"$dir/classes",$payment) + $sources)
    Invoke-ProbeStep "$Jdk/bin/jar.exe" @('cf',"$dir/code.jar",'-C',"$dir/classes",'.')
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--release','--lib',$android,'--min-api','26','--output',"$dir/dex","$dir/code.jar")
    Invoke-ProbeStep "$Jdk/bin/jar.exe" @('uf',"$dir/raw.apk",'-C',"$dir/dex",'classes.dex')
    Invoke-ProbeStep "$bt/zipalign.exe" @('-f','4',"$dir/raw.apk","$dir/aligned.apk")
    # Dedicated local test key. Never use monthly ledger release credentials.
    $key = 'out/quicktest/probe.p12'
    $pass = 'out/quicktest/probe.env'
    if (!(Test-Path -LiteralPath $key)) {
        [IO.File]::WriteAllText((Join-Path $PWD $pass),[Guid]::NewGuid().ToString('N'))
        Invoke-ProbeStep "$Jdk/bin/keytool.exe" @('-genkeypair','-alias','probe','-keystore',$key,'-storepass:file',$pass,'-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Yueji QuickTest Only')
    }
    $apk = 'out/Yueji-QuickTest-0.2.0.apk'
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$key,'--ks-key-alias','probe','--ks-pass',"file:$pass",'--v4-signing-enabled','false','--out',$apk,"$dir/aligned.apk")
    Invoke-ProbeStep "$Jdk/bin/java.exe" @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose','--print-certs',$apk)
    Invoke-ProbeStep "$bt/zipalign.exe" @('-c','4',$apk)
    $manifest = (& "$bt/aapt2.exe" dump badging $apk) -join [Environment]::NewLine
    if ($LASTEXITCODE -ne 0 -or !$manifest.Contains("package: name='io.github.ankissa.yueji.quicktest' versionCode='2' versionName='0.2.0'") -or $manifest.Contains('uses-permission:')) {
        throw 'Unexpected QuickTest package, version or permissions'
    }
    Get-FileHash -LiteralPath $apk -Algorithm SHA256
} finally {
    Pop-Location
}
