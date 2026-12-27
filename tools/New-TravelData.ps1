param(
 [Parameter(Mandatory)][string]$KeyPath,
 [Parameter(Mandatory)][string]$Destination,
 [Parameter(Mandatory)][int]$Revision,
 [Parameter(Mandatory)][int[]]$Versions,
 [string]$Assets="$PSScriptRoot/../app/src/main/assets"
)
$ErrorActionPreference='Stop'
if($Versions.Count -ne 5 -or $Revision -lt 1 -or ($Versions|Where-Object {$_ -lt 1}|Measure-Object).Count){throw 'Invalid versions'}
if(Test-Path -LiteralPath $Destination){throw 'Choose a new output directory'}
$rsa=[Security.Cryptography.RSA]::Create()
$raw=[Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($KeyPath),$null,'CurrentUser')
$used=0
$rsa.ImportPkcs8PrivateKey($raw,[ref]$used)
[Array]::Clear($raw,0,$raw.Length)
if([Convert]::ToBase64String($rsa.ExportSubjectPublicKeyInfo()) -cne [Convert]::ToBase64String([IO.File]::ReadAllBytes("$Assets/map.pub"))){throw 'Wrong key'}
$buf=[IO.MemoryStream]::new()
function Write-Integer([int]$n){$buf.Write([BitConverter]::GetBytes([Net.IPAddress]::HostToNetworkOrder($n)))}
foreach($file in 'metro.tsv','city.bin','OSM.txt','amenities.tsv'){
 $payload=[IO.File]::ReadAllBytes("$Assets/$file")
 Write-Integer $payload.Length
 $buf.Write($payload)
}
$files=[ordered]@{'metro.wmap'=$buf.ToArray();'tariffs.json'=[IO.File]::ReadAllBytes("$Assets/tariffs.json")}
foreach($part in @(@('schedule.json','times.tsv'),@('transfers.json','guide.tsv'))){
 $files[$part[0]]=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject ([IO.File]::ReadAllLines("$Assets/$($part[1])")) -Compress))
}
$files['closures.json']=[IO.File]::ReadAllBytes("$Assets/closures.json")
$meta=[ordered]@{format='WifiMetroData1';revision=$Revision;files=[ordered]@{}}
$i=0
foreach($name in $files.Keys){
 $content=$files[$name]
 if(($content.Length -le 0 -or $content.Length -gt 4000000)){throw "Invalid size $name"}
 $meta.files[$name]=[ordered]@{version=$Versions[$i++];bytes=$content.Length;sha256=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($content)).ToLowerInvariant()}
}
$body=[Text.Encoding]::UTF8.GetBytes(($meta|ConvertTo-Json -Depth 6 -Compress))
$signature=$rsa.SignData($body,[Security.Cryptography.HashAlgorithmName]::SHA256,[Security.Cryptography.RSASignaturePadding]::Pkcs1)
$rsa.Dispose()
$manifest=[Text.Encoding]::UTF8.GetBytes((@{signed=[Convert]::ToBase64String($body);signature=[Convert]::ToBase64String($signature)} | ConvertTo-Json -Compress))
$buf=[IO.MemoryStream]::new()
Write-Integer 0x574d3332
Write-Integer $manifest.Length
$buf.Write($manifest)
foreach($name in $files.Keys){$buf.Write($files[$name])}
if($buf.Length -gt 8000000){throw 'Package too large'}
New-Item -ItemType Directory -Path $Destination|Out-Null
foreach($name in $files.Keys){[IO.File]::WriteAllBytes("$Destination/$name",$files[$name])}
[IO.File]::WriteAllBytes("$Destination/manifest.json",$manifest)
[IO.File]::WriteAllBytes("$Destination/WifiMetro-$Revision.wdata",$buf.ToArray())
