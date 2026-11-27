param([Parameter(Mandatory)][switch]$CreateSyntheticFixture, [switch]$CheckErssSimulator)

$ErrorActionPreference = 'Stop'
if (!$CreateSyntheticFixture) { throw 'This check writes a synthetic incident and responder to an empty local workspace database.' }
$root = Split-Path $PSScriptRoot -Parent
$state = Join-Path $root '.local-run'
$secrets = Get-Content (Join-Path $state 'secrets.json') -Raw | ConvertFrom-Json
$gateway = 'http://127.0.0.1:8888'

function Request-Local($method, $path, $headers = @{}, $body = $null, $status = 200) {
  $request = @{
    Uri = $gateway + $path
    Method = $method
    Headers = $headers
    TimeoutSec = 45
    SkipHttpErrorCheck = $true
  }
  if ($null -ne $body) {
    $request.Body = $body | ConvertTo-Json -Depth 8
    $request.ContentType = 'application/json'
  }
  $response = Invoke-WebRequest @request
  if ($response.StatusCode -ne $status) {
    throw "$method $path returned HTTP $($response.StatusCode), expected $status"
  }
  if ($response.Content) { return ($response.Content | ConvertFrom-Json -NoEnumerate) }
}

function New-ResponderFixture($name, $type, $longitude) {
  $point = Request-Local POST '/locations' $administrator @{
    latitude=0; longitude=$longitude; address="Synthetic response point for $name"
  } -status 201
  return Request-Local POST '/responders/create' $administrator @{
    name=$name; stationLocation="Synthetic response point for $name"; type=$type; locationId=$point.locationId
  }
}

$admin = Request-Local POST '/login' -body @{username='local-admin'; password=$secrets.localAdminPassword}
$administrator = @{Authorization='Bearer ' + $admin.jwtToken}
if (!$admin.jwtToken -or $admin.userId -le 0) { throw 'Local admin sign-in did not return a usable identity' }
Write-Output 'Local admin login passed'

$incidents = Request-Local GET '/incidents' $administrator
$responders = Request-Local GET '/responders' $administrator
if ($incidents.Count -ne 0 -or $responders.Count -ne 0) {
  throw 'Synthetic workflow requires empty incident and responder databases to avoid assigning any existing responder.'
}

$name = 'local-test-responder'
$password = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
$far = New-ResponderFixture 'local-test-far' 'FIREFIGHTER' 20.5
$backup = New-ResponderFixture 'local-test-backup' 'FIREFIGHTER' 20.1
$profile = New-ResponderFixture $name 'FIREFIGHTER' 20.01
$offDuty = New-ResponderFixture 'local-test-off-duty' 'FIREFIGHTER' 20.002
New-ResponderFixture 'local-test-police' 'POLICE_OFFICER' 20.003 | Out-Null
Request-Local PATCH "/responders/$($offDuty.responderId)/OFF_DUTY" $administrator @{} | Out-Null
$id = $profile.responderId
if ($id -le 0) { throw 'Responder profile missing' }

$created = Request-Local POST '/register' $administrator @{username=$name; password=$password; role='RESPONDER'}
if ($created.role -ne 'RESPONDER' -or $created.PSObject.Properties.Name -contains 'password') { throw 'Unexpected account response' }
@{username=$name; password=$password} | ConvertTo-Json | Set-Content (Join-Path $state 'responder-fixture.json')
$staff = Request-Local POST '/login' -body @{username=$name; password=$password}
if (!$staff.jwtToken -or $staff.responderId -ne $id) { throw 'Responder sign-in did not match the provisioned profile' }
$responder = @{Authorization='Bearer ' + $staff.jwtToken}
Write-Output 'Responder provisioning and login passed'

$receipt = Request-Local POST '/incidents/create' -body @{
  type='FIRE'; victimContact='SYNTHETIC-CALLBACK'
  incidentLocation=@{latitude=0; longitude=20.001; address='Synthetic incident fixture'}
} -status 201
$incidentId = $receipt.incidentId
if ($incidentId -le 0 -or $receipt.status -ne 'NEW') { throw 'Incident receipt missing' }
Write-Output 'Incident receipt and editable location passed'

$current = Request-Local GET "/responders/$id" $responder
if ($current.status -ne 'ASSIGNED' -or $current.incidentId -ne $incidentId) {
  throw 'The nearest available firefighter was not assigned'
}
$incident = Request-Local GET "/incidents/$incidentId" $responder
if ($incident.incidentLocation.address -ne 'Synthetic incident fixture' -or $incident.victimContact -ne 'SYNTHETIC-CALLBACK') {
  throw 'Incident details were not persisted'
}
if ($incident.responderIds.Count -ne 1 -or $incident.responderIds[0] -ne $id) {
  throw 'Expected exactly one primary assignment to the nearest available firefighter'
}
Write-Output 'Nearest eligible primary assignment and incident detail retrieval passed'

Request-Local PUT "/responders/request-additional/$incidentId/FIREFIGHTER" $responder @{} | Out-Null
$additional = Request-Local GET "/responders/$($backup.responderId)" $responder
$unassigned = Request-Local GET "/responders/$($far.responderId)" $responder
if ($additional.status -ne 'ASSIGNED' -or $additional.incidentId -ne $incidentId -or $unassigned.status -ne 'AVAILABLE') {
  throw 'Expected the nearer of the remaining firefighters to receive the additional assignment'
}
Request-Local PUT "/responders/request-additional/$incidentId/PARAMEDIC" $responder @{} -status 409 | Out-Null
Write-Output 'Nearest additional assignment and unavailable-type response passed'

foreach ($nextStatus in 'ON_ROUTE','ON_SCENE','AVAILABLE','OFF_DUTY') {
  $changed = Request-Local PATCH "/responders/$id/$nextStatus" $responder @{}
  if ($changed.status -ne $nextStatus) { throw "Status $nextStatus not confirmed" }
  Write-Output "Responder status $nextStatus passed"
}
$history = Request-Local GET "/responders/$id/history" $responder
if (@($history | Where-Object {$_.eventType -eq 'STATUS_CHANGED' -and $_.actor -eq $name}).Count -lt 4) {
  throw 'Responder history did not record the authenticated actor for the four transitions'
}
if (@($history | Where-Object {$_.eventType -eq 'ASSIGNED' -and $_.incidentId -eq $incidentId}).Count -ne 1) {
  throw 'Responder assignment missing from history'
}
$incident = Request-Local GET "/incidents/$incidentId" $administrator
if ($incident.status -ne 'IN_PROGRESS') { throw 'Incident progress was not retained after release and off-duty' }
Write-Output 'Responder history and incident progress passed'

if ($CheckErssSimulator) {
  $requestId = [guid]::NewGuid().ToString()
  $fixture = @{requestId=$requestId; type='SOS_REQUEST'; incidentLocation=@{address='Fictional simulator test site'}}
  $simulator = Request-Local POST '/incidents/erss-simulator' -body $fixture -status 202
  $replay = Request-Local POST '/incidents/erss-simulator' -body $fixture -status 202
  if ($simulator.incidentId -le 0 -or $replay.incidentId -ne $simulator.incidentId) {
    throw 'Simulator replay did not return the original incident ID'
  }
  $fixture.incidentLocation.address = 'Different fictional test site'
  Request-Local POST '/incidents/erss-simulator' -body $fixture -status 409 | Out-Null

  $simulatorId = $simulator.incidentId
  $deadline = (Get-Date).AddSeconds(30)
  do {
    $stored = Request-Local GET "/incidents/$simulatorId" $administrator
    if ($stored.erssHandoff.state -eq 'SIMULATOR_ACKNOWLEDGED') { break }
    Start-Sleep -Milliseconds 500
  } while ((Get-Date) -lt $deadline)
  if ($stored.erssHandoff.simulatorReference -ne "SIM-$requestId" -or $stored.responderIds.Count -ne 0) {
    throw 'Simulator acknowledgement or responder isolation did not match expectations'
  }
  Request-Local PUT "/responders/request-additional/$simulatorId/FIREFIGHTER" $administrator @{} -status 422 | Out-Null
  Write-Output 'Simulator receipt, replay, acknowledgement, and dispatch isolation passed'
}

Write-Output 'Synthetic fixture retained in the isolated database. Fixture credentials are in ignored .local-run/responder-fixture.json.'
