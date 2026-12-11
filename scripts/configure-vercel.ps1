param([Parameter(Mandatory)][string]$GatewayUrl)
$ErrorActionPreference = 'Stop'
$gateway = [Uri]$GatewayUrl
if ($gateway.Scheme -ne 'https' -or $gateway.Host -notlike '*.onrender.com' -or
    $gateway.UserInfo -or $gateway.Query -or $gateway.Fragment -or $gateway.AbsolutePath -ne '/' -or
    !$gateway.IsDefaultPort) {
    throw 'Use the HTTPS Render gateway origin, without credentials, a port, path, or query.'
}
$root = Split-Path $PSScriptRoot -Parent
$config = [ordered]@{
    '$schema' = 'https://openapi.vercel.sh/vercel.json'
    framework = 'angular'
    buildCommand = 'npm run build'
    installCommand = 'npm ci'
    outputDirectory = 'dist/emergency-response-platform/browser'
    headers = @(@{source='/api/:path*'; headers=@(@{key='Cache-Control';value='no-store'})})
    rewrites = @(
        @{source='/api/:path*';destination=($gateway.GetLeftPart([UriPartial]::Authority)+'/:path*')},
        @{source='/:path*';destination='/index.html'}
    )
}
$target = Join-Path $root 'Frontend-ERCP/emergency-response-platform/vercel.json'
[IO.File]::WriteAllText($target, ($config | ConvertTo-Json -Depth 8)+"`n", [Text.UTF8Encoding]::new($false))
Write-Output "Wrote $target. Review and commit it before deploying Vercel."
