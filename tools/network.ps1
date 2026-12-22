$ErrorActionPreference='Stop'
. "$PSScriptRoot\env.ps1"
$packages=@(
'computer.iroh:iroh:2.0.0:jar',
'computer.iroh:iroh-android:2.0.0:aar',
'net.java.dev.jna:jna:5.17.0:aar',
'net.java.dev.jna:jna:5.17.0:jar',
'org.jetbrains.kotlin:kotlin-stdlib:2.2.21:jar',
'org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0:jar',
'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0:jar',
'org.jetbrains.kotlin:kotlin-compiler-embeddable:2.2.21:jar',
'org.jetbrains.kotlin:kotlin-script-runtime:2.2.21:jar',
'org.jetbrains.kotlin:kotlin-reflect:1.6.10:jar',
'org.jetbrains.kotlin:kotlin-daemon-embeddable:2.2.21:jar',
'org.jetbrains:annotations:23.0.0:jar',
'org.jetbrains.intellij.deps:trove4j:1.0.20200330:jar')
$dest=Join-Path $Build 'network'
New-Item -ItemType Directory -Force -Path $dest | Out-Null
foreach($spec in $packages){
    $g,$n,$v,$e=$spec.Split(':')
    $url='https://repo.maven.apache.org/maven2/'+$g.Replace('.','/')+"/$n/$v/$n-$v.$e"
    $path=Join-Path $dest "$n.$e"
    if (!(Test-Path "$path.sha1")){curl.exe -fLsS --max-time 90 --retry 2 -o "$path.sha1" "$url.sha1"; if($LASTEXITCODE){Write-Warning "checksum unavailable $spec"; continue}}
    $expected=((Get-Content -LiteralPath "$path.sha1" -Raw).Trim() -split '\s+')[0]
    if(!(Test-Path -LiteralPath $path) -or ((Get-FileHash -LiteralPath $path -Algorithm SHA1).Hash -ne $expected)){
        curl.exe -fLsS --max-time 400 --retry 2 -o $path $url
        if($LASTEXITCODE){Write-Warning "unavailable $spec"; continue}
    }
    if((Get-FileHash -LiteralPath $path -Algorithm SHA1).Hash -ne $expected) {throw $spec}
    Write-Output ("verified "+$n+"."+$e+" "+(Get-Item -LiteralPath $path).Length)
    if($e -eq 'aar'){
        New-Item -ItemType Directory -Force -Path "$dest\$n" | Out-Null
        tar.exe -xf $path -C "$dest\$n"
    }
}
