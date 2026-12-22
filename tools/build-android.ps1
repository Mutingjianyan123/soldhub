param([switch]$Incremental)
$ErrorActionPreference='Stop'
. "$PSScriptRoot\env.ps1"
function Require-Success([string]$name){if($LASTEXITCODE -ne 0){throw "$name failed with exit $LASTEXITCODE"}}
$out=Join-Path $Build 'apk'
$network=Join-Path $Build 'network'
$jdk="$env:JAVA_HOME\bin"
$apk=Join-Path $Release 'Jianlian-1.0.0.apk'
foreach($p in @('classes','dex','libs','native')){New-Item -Path "$out\$p" -ItemType Directory -Force | Out-Null}
New-Item -Path $Release -ItemType Directory -Force | Out-Null
& "$SdkTools\aapt2.exe" compile --dir "$Root\android\res" -o "$out\res.zip"
Require-Success 'resources'
& "$SdkTools\aapt2.exe" link --manifest "$Root\android\AndroidManifest.xml" -I "$AndroidJar" -o "$out\plain.apk" --min-sdk-version 26 --target-sdk-version 36 --auto-add-overlay "$out\res.zip"
Require-Success 'manifest'
$libs=@("$network\channel.jar","$network\iroh.jar","$network\iroh-android\classes.jar","$network\jna\classes.jar","$network\kotlin-stdlib.jar","$network\kotlinx-coroutines-core-jvm.jar","$network\kotlinx-coroutines-android.jar","$network\annotations.jar","$Build\zxing-core.jar")
$src=Get-ChildItem -LiteralPath "$Root\android\src" -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
& "$jdk\javac.exe" -encoding UTF-8 --release 8 -Xlint:-options -cp ($AndroidJar+';'+($libs -join ';')) -d "$out\classes" $src
Require-Success 'java'
& "$jdk\jar.exe" --create --file "$out\app.jar" -C "$out\classes" .
Require-Success 'app jar'
if(!($Incremental -and (Test-Path "$out\libs\classes.dex"))){
    & "$jdk\java.exe" -Xmx2200m -cp "$SdkTools\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $AndroidJar --output "$out\libs" $libs
    Require-Success 'dependency dex'
}
$cp=@()
foreach($lib in $libs){$cp+='--classpath';$cp+=$lib}
& "$jdk\java.exe" -Xmx1600m -cp "$SdkTools\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $AndroidJar --output "$out\dex" "$out\app.jar" $cp
Require-Success 'app dex'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[System.IO.Compression.ZipFile]::Open("$out\plain.apk",[IO.Compression.ZipArchiveMode]::Update)
try{
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,"$out\dex\classes.dex","classes.dex")|Out-Null
    $idx=2
    foreach($dex in (Get-ChildItem "$out\libs" -Filter '*.dex' | Sort-Object Name)){
       [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$dex.FullName,"classes$idx.dex")|Out-Null
       $idx++
    }
    foreach($arch in @('arm64-v8a','x86_64','armeabi-v7a','x86')){
        foreach($lib in @('iroh-android','jna')){
            foreach($so in Get-ChildItem -LiteralPath "$network\$lib\jni\$arch" -Filter '*.so'){
                [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$so.FullName,"lib/$arch/"+$so.Name)|Out-Null
            }
        }
    }
    foreach($lib in $libs){
        $reader=[IO.Compression.ZipFile]::OpenRead($lib)
        try{foreach($file in $reader.Entries){
            if($file.FullName -match '^META-INF/services/.+|^META-INF/[^/]+\.version$|^kotlin/.*\.kotlin_builtins$'){
                if($null -ne $zip.GetEntry($file.FullName)){continue}
                $input=$file.Open();$output=$zip.CreateEntry($file.FullName).Open()
                try{$input.CopyTo($output)}finally{$input.Dispose();$output.Dispose()}
            }
        }}finally{$reader.Dispose()}
    }
} finally {$zip.Dispose()}
& "$SdkTools\zipalign.exe" -f -P 16 4 "$out\plain.apk" "$out\aligned.apk"
Require-Success 'alignment'
$keys=Join-Path $Root '.keys'
New-Item $keys -ItemType Directory -Force | Out-Null
$secret=Join-Path $keys 'installer.dpapi'
$ks=Join-Path $keys 'jianlian.p12'
Add-Type -AssemblyName System.Security
if(!(Test-Path -LiteralPath $secret)){
    if(Test-Path -LiteralPath $ks){throw 'Existing key password is unavailable'}
    $bytes=New-Object byte[] 36
    $r=[Security.Cryptography.RandomNumberGenerator]::Create();$r.GetBytes($bytes);$r.Dispose()
    [IO.File]::WriteAllBytes($secret,[Security.Cryptography.ProtectedData]::Protect($bytes,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))
}
$env:JL_STORE_PASS=[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($secret),$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))
try{
    if(!(Test-Path -LiteralPath $ks)){
        & "$jdk\keytool.exe" -genkeypair -keystore $ks -alias jianlian -storetype PKCS12 -storepass:env JL_STORE_PASS -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 10000 -dname 'CN=Jianlian Android, OU=Local Distribution, O=Jianlian'
        Require-Success 'key creation'
    }
    & "$jdk\java.exe" -jar "$SdkTools\lib\apksigner.jar" sign --ks $ks --ks-key-alias jianlian --ks-pass env:JL_STORE_PASS --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out $apk "$out\aligned.apk"
    Require-Success 'apk signing'
}finally{[Environment]::SetEnvironmentVariable('JL_STORE_PASS',$null,'Process')}
& "$jdk\java.exe" -jar "$SdkTools\lib\apksigner.jar" verify --verbose --print-certs $apk
Require-Success 'apk verification'
& "$SdkTools\zipalign.exe" -c -P 16 4 $apk
Require-Success 'apk alignment verification'
Get-Item $apk|Select-Object Name,Length
