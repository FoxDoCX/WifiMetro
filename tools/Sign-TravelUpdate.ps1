param([Parameter(Mandatory)][string]$KeyPath,[switch]$Preview)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$dir=Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
[IO.Directory]::CreateDirectory($dir)|Out-Null
$previousToken=$env:GH_TOKEN
$env:GIT_TERMINAL_PROMPT='0'
$env:GCM_INTERACTIVE='never'
$pub=[IO.File]::ReadAllBytes("$root/app/src/main/assets/map.pub")
if([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($pub)) -ne '5C66B6A983A4C80824A480A993E6A3FB58729DD2388ECF983D2B1EE728C1C89F'){throw 'Wrong public key'}
$rsa=[Security.Cryptography.RSA]::Create()
try {
    $used=0
    $rsa.ImportSubjectPublicKeyInfo($pub,[ref]$used)
    $remote="https://raw.githubusercontent.com/FoxDoCX/WifiMetro/main/updates"
    foreach($file in 'manifest.json','metro.wmap','tariffs.json','schedule.json','transfers.json','closures.json'){
        Invoke-WebRequest "$remote/$file" -OutFile "$dir/$file" -TimeoutSec 60
    }
    $prev=Get-Content "$dir/manifest.json" -Raw|ConvertFrom-Json
    if(!$rsa.VerifyData([Convert]::FromBase64String($prev.signed),[Convert]::FromBase64String($prev.signature),'SHA256',[Security.Cryptography.RSASignaturePadding]::Pkcs1)){throw 'Invalid base signature'}
    $cred=("protocol=https"+[char]10+"host=github.com"+[char]10+"path=FoxDoCX/WifiMetro.git"+[char]10+[char]10|git credential fill)
    $token=($cred|Where-Object {$_ -like 'password=*'}) -replace '^password=',''
    if(!$token){throw 'No GitHub credential'}
    $env:GH_TOKEN=$token
    python -I "$PSScriptRoot/publish_data.py" local $dir
    if($LASTEXITCODE){throw 'Evidence validation failed'}
    if(!(Test-Path "$dir/body")){return}
    $body=[IO.File]::ReadAllBytes("$dir/body")
    $meta=[Text.Encoding]::UTF8.GetString($body)|ConvertFrom-Json
    "Candidate revision $($meta.revision), map $($meta.files.'metro.wmap'.version)"
    if($Preview){return}
    $raw=[Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes((Resolve-Path $KeyPath).Path),$null,'CurrentUser')
    try {$rsa.ImportPkcs8PrivateKey($raw,[ref]$used)} finally {[Array]::Clear($raw,0,$raw.Length)}
    if([Convert]::ToBase64String($rsa.ExportSubjectPublicKeyInfo()) -cne [Convert]::ToBase64String($pub)){throw 'Wrong signing key'}
    $signature=$rsa.SignData($body,'SHA256',[Security.Cryptography.RSASignaturePadding]::Pkcs1)
    $payload=@{ref='main';inputs=@{reports=(Get-Content "$dir/ids" -Raw);signature=[Convert]::ToBase64String($signature)}}|ConvertTo-Json
    $uri='https://api.github.com/repos/FoxDoCX/WifiMetro/actions/workflows/publish-data.yml/dispatches'
    $reply=Invoke-WebRequest $uri -Method Post -Headers @{Authorization="Bearer $token"} -ContentType 'application/json' -Body $payload
    "Requested verification and publication: $($reply.StatusCode)"
} finally {
    $rsa.Dispose()
    $env:GH_TOKEN=$previousToken
    foreach($file in 'body','ids','manifest.json','metro.wmap','tariffs.json','schedule.json','transfers.json','closures.json'){if(Test-Path "$dir/$file"){[IO.File]::Delete("$dir/$file")}}
    [IO.Directory]::Delete($dir)
}
