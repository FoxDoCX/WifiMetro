# Local, manual signing only. The output is never uploaded by this command.
param([Parameter(Mandatory)][string]$KeyPath,
      [Parameter(Mandatory)][string]$InputFile,
      [Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference='Stop'
$spec = Get-Content -LiteralPath $InputFile -Raw -Encoding UTF8 | ConvertFrom-Json
if ($spec.format -cne 'WifiMetroPortals1' -or $spec.revision -isnot [long] -or ($spec.revision -lt 1 -or $spec.revision -gt [int]::MaxValue) -or $spec.paths -isnot [array] -or $spec.paths.Count -gt 32) { throw 'Invalid portal manifest' }
$seen = @{}
$paths = @(
    foreach ($row in $spec.paths) {
        $path = $row.path
        if ($row.city -cnotin 'msk','spb' -or $path -cnotmatch '^/(?:(spb|metro)/)?[a-z0-9_-]{1,32}\z' -or
            $path -in '/auth','/new','/spb','/spb/new','/metro' -or $path -match '/(identification|gapi|login|logout|init|check)$' -or
            ($path.StartsWith('/spb/') -and $row.city -ne 'spb') -or ($path.StartsWith('/metro/') -and $row.city -ne 'msk') -or $seen.ContainsKey($path)) { throw 'Invalid path or city' }
        $seen[$path] = $true
        [ordered]@{path=$path;city=$row.city}
    }
)
$body = [Text.Encoding]::UTF8.GetBytes(([ordered]@{format='WifiMetroPortals1';revision=$spec.revision;paths=$paths}|ConvertTo-Json -Compress -Depth 5))
$rsa = [Security.Cryptography.RSA]::Create()
try {
    $raw = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $KeyPath).Path),$null,'CurrentUser')
    $used=0
    try { $rsa.ImportPkcs8PrivateKey($raw,[ref]$used) } finally { [Array]::Clear($raw,0,$raw.Length) }
    $public = [IO.File]::ReadAllBytes("$PSScriptRoot/../app/src/main/assets/map.pub")
    if ([Convert]::ToBase64String($rsa.ExportSubjectPublicKeyInfo()) -cne [Convert]::ToBase64String($public)) { throw 'Wrong signing key' }
    $sig = $rsa.SignData($body,[Security.Cryptography.HashAlgorithmName]::SHA256,[Security.Cryptography.RSASignaturePadding]::Pkcs1)
    $json = [ordered]@{signed=[Convert]::ToBase64String($body);signature=[Convert]::ToBase64String($sig)}|ConvertTo-Json -Compress
    $out = [IO.File]::Open($Destination,[IO.FileMode]::CreateNew)
    try { $out.Write([Text.Encoding]::UTF8.GetBytes($json)) } finally { $out.Dispose() }
} finally { $rsa.Dispose() }
