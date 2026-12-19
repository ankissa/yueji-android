param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
function Invoke-ReviewTool([string]$Program, [string[]]$Parameters) {
    & $Program @Parameters
    if ($LASTEXITCODE -ne 0) { throw "$Program failed ($LASTEXITCODE)" }
}
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $bt = Join-Path $Sdk 'build-tools/35.0.0'
    $android = Join-Path $Sdk 'platforms/android-35/android.jar'
    $base = 'out/reviewtest'
    $dir = "$base/" + [Guid]::NewGuid().ToString('N')
    New-Item -ItemType Directory -Path "$dir/classes","$dir/dex","$dir/tests" | Out-Null
    $java = "$Jdk/bin/java.exe"
    Invoke-ReviewTool "$Jdk/bin/javac.exe" @('-encoding','UTF-8','--release','8','-d',"$dir/tests",'reviewtest/src/Trial.java','reviewtest/tests/TrialTest.java')
    Invoke-ReviewTool $java @('-ea','-cp',"$dir/tests",'io.github.ankissa.yueji.reviewtest.TrialTest')
    Invoke-ReviewTool "$bt/aapt2.exe" @('compile','--dir','reviewtest/res','-o',"$dir/res.zip")
    Invoke-ReviewTool "$bt/aapt2.exe" @('link','-o',"$dir/raw.apk",'-I',$android,'--manifest','reviewtest/AndroidManifest.xml',"$dir/res.zip")
    $sources = (Get-ChildItem -LiteralPath 'reviewtest/src' -Filter '*.java').FullName
    Invoke-ReviewTool "$Jdk/bin/javac.exe" (@('-encoding','UTF-8','--release','8','-classpath',$android,'-d',"$dir/classes") + $sources)
    Invoke-ReviewTool "$Jdk/bin/jar.exe" @('cf',"$dir/code.jar",'-C',"$dir/classes",'.')
    Invoke-ReviewTool $java @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--release','--lib',$android,'--min-api','26','--output',"$dir/dex","$dir/code.jar")
    Invoke-ReviewTool "$Jdk/bin/jar.exe" @('uf',"$dir/raw.apk",'-C',"$dir/dex",'classes.dex')
    Invoke-ReviewTool "$bt/zipalign.exe" @('-f','4',"$dir/raw.apk","$dir/aligned.apk")
    # Isolated test certificate, kept in ignored build output.
    $key = "$base/review.p12"
    $pass = "$base/review.env"
    if (!(Test-Path -LiteralPath $key)) {
        if (Test-Path -LiteralPath $pass) { throw 'Missing test keystore' }
        [IO.File]::WriteAllText((Join-Path $PWD $pass),[Guid]::NewGuid().ToString('N'))
        Invoke-ReviewTool "$Jdk/bin/keytool.exe" @('-genkeypair','-alias','review','-keystore',$key,'-storepass:file',$pass,'-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Yueji ReviewTest Only')
    }
    $apk = 'out/Yueji-ReviewTest-0.1.0.apk'
    Invoke-ReviewTool $java @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$key,'--ks-key-alias','review','--ks-pass',"file:$pass",'--out',$apk,"$dir/aligned.apk")
    Invoke-ReviewTool $java @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose','--print-certs',$apk)
    Invoke-ReviewTool "$bt/zipalign.exe" @('-c','4',$apk)
    $badging = & "$bt/aapt2.exe" dump badging $apk
    $permissions = @($badging | Where-Object { $_ -like 'uses-permission*' })
    if ($LASTEXITCODE -ne 0 -or !$badging[0].Contains("package: name='io.github.ankissa.yueji.reviewtest' versionCode='1' versionName='0.1.0'") -or
        $permissions.Count -ne 1 -or !$permissions[0].Contains("'android.permission.SYSTEM_ALERT_WINDOW'")) {
        throw 'Unexpected ReviewTest package, version or permissions'
    }
    $hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $(Split-Path $apk -Leaf)" | Set-Content "$apk.sha256" -Encoding ascii
    $badging[0]
    $permissions
    $hash
} finally {
    Pop-Location
}
