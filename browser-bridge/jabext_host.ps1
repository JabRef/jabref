# JabRef browser-extension fulltext native-messaging host — Windows mirror.
#
# Same protocol as jabext_host.py (req~bxf.*~1); on Windows the native-messaging
# host is PowerShell, launched via jabext_host.bat. Drivable by the same e2e
# harness (e2e_test.py) as the Python host.
#
# Structure: one main thread runs an event loop over HTTP requests, extension
# replies and timeouts, so a fetch that takes minutes blocks neither the health
# check nor other fetches. A small background runspace owns the blocking stdin
# native-messaging read and hands replies over through a queue.
# The [FIDDLY] spots are where PowerShell is bulkier than Python:
#   - ephemeral port (HttpListener has no port-0 auto-assign)  -> Get-FreePort
#   - manual stdio byte framing                                -> Read/Write-Frame
$ErrorActionPreference = 'Stop'

$ProviderName    = 'jabext-bridge'
$DisplayName     = 'JabRef Browser Extension (experimental)'
$ProtocolVersion = 1
$FetchTimeoutMs  = 300000
$MathTimeoutMs   = 10000
$MaxHttpBody     = 65536

# test/CI hook via $env:JABEXT_CONFIG_BASE; else the real per-user JabRef config
$ConfigBase = if ($env:JABEXT_CONFIG_BASE) { $env:JABEXT_CONFIG_BASE } else { Join-Path $env:APPDATA 'JabRef' }
$DiscoveryDir = Join-Path $ConfigBase 'fulltext-providers'
$TokenDir     = Join-Path $ConfigBase 'fulltext-providers-state'
$StatusFor = @{ 'no-pdf-found'=404; 'no-adapter'=404; 'auth-required'=403;
                'not-reachable'=502; 'timeout'=504; 'busy'=503; 'bad-request'=400;
                'internal-error'=500 }

function Ensure-Token {
    New-Item -ItemType Directory -Force -Path $TokenDir | Out-Null
    $f = Join-Path $TokenDir "$ProviderName.token"
    if ((Test-Path $f) -and (Get-Item $f).Length -gt 0) { return @($f, (Get-Content $f -Raw).Trim()) }
    $bytes = New-Object byte[] 32; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $tok = [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','-').Replace('/','_')
    Set-Content -Path $f -Value $tok -NoNewline    # %APPDATA% is already user-only ACL
    return @($f, $tok)
}

# State shared with the reader runspace: it only enqueues replies and signals.
# Everything else (pending requests, stdout, HTTP) belongs to the main thread.
$Sync = [hashtable]::Synchronized(@{
    Replies = [System.Collections.Concurrent.ConcurrentQueue[object]]::new()
    Signal  = [System.Threading.SemaphoreSlim]::new(0)
    Done    = $false
})
$Pending = @{}                                      # requestId -> @{ Ctx; Deadline; Kind }
$Seq = 0
$Out = $null

function Write-Frame($obj) {                        # [FIDDLY] manual 4-byte len + json
    $data = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Compress -Depth 6))
    $Out.Write([BitConverter]::GetBytes([int]$data.Length), 0, 4)
    $Out.Write($data, 0, $data.Length); $Out.Flush()
}

$Gone = @{ error = 'not-reachable'; message = 'browser extension disconnected (native-messaging stdin closed)' }

# Forwards the request to the extension and parks the HTTP exchange until the
# reply, the timeout or stdin EOF; the main loop stays free for other requests
# (a health check must not wait behind a fetch that takes minutes).
function Start-RoundTrip($ctx, [string]$kind, [hashtable]$msg, [int]$timeoutMs) {
    $script:Seq++
    $rid = "r$PID-$script:Seq"                    # unique across host restarts: the extension names downloads after it
    $msg['requestId'] = $rid
    try { Write-Frame $msg } catch { Send-Err $ctx 502 $Gone.error $Gone.message; return }   # stdout closed: browser gone
    $Pending[$rid] = @{ Ctx = $ctx; Kind = $kind; Deadline = [DateTime]::UtcNow.AddMilliseconds($timeoutMs) }
}

function Get-FreePort {                              # [FIDDLY] HttpListener has no port 0
    $l = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $l.Start(); $p = $l.LocalEndpoint.Port; $l.Stop(); return $p
}

# --- HTTP helpers (mirror the Python Handler one-for-one) ---
# Explicit (no ?? operator) so this also runs on Windows PowerShell 5.1, which
# JabRefHost.bat falls back to when pwsh.exe is absent.
function Status-For($code) { if ($StatusFor.ContainsKey($code)) { $StatusFor[$code] } else { 500 } }
function Msg-Of($r)        { if ($r.message) { $r.message } else { $r.error } }

function Send-Json($ctx, [int]$status, $obj) {
    $data = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Compress -Depth 6))
    $ctx.Response.StatusCode = $status
    $ctx.Response.ContentType = 'application/json'
    $ctx.Response.ContentLength64 = $data.Length
    $ctx.Response.OutputStream.Write($data, 0, $data.Length)
    $ctx.Response.OutputStream.Close()
}
function Send-Err($ctx, [int]$status, $code, $msg) { Send-Json $ctx $status @{ error = $code; message = $msg } }

function Reject-Origin($ctx) {
    $o = $ctx.Request.Headers['Origin']
    if ([string]::IsNullOrEmpty($o) -or $o -eq 'null') { return $false }
    Send-Err $ctx 403 'bad-request' 'Origin header rejected'; return $true
}
function Reject-Bearer($ctx) {
    $a = [string]$ctx.Request.Headers['Authorization']
    if (-not $a.StartsWith('Bearer ') -or ($a.Substring(7).Trim() -cne $Bearer)) {
        Send-Err $ctx 401 'bad-request' 'Missing or invalid bearer token'; return $true
    }
    return $false
}
function Read-Body($ctx) {
    $sr = New-Object IO.StreamReader($ctx.Request.InputStream, [Text.Encoding]::UTF8)
    try { $t = $sr.ReadToEnd() } finally { $sr.Close() }
    if ([string]::IsNullOrWhiteSpace($t)) { return @{} }
    $b = ConvertFrom-Json -InputObject $t
    if ($b -isnot [pscustomobject]) { throw 'Request body must be a JSON object' }
    return $b
}

function Handle-Context($ctx) {
    $path = $ctx.Request.Url.AbsolutePath
    $method = $ctx.Request.HttpMethod

    if ($method -eq 'GET' -and $path -eq '/v1/health') {
        if (Reject-Origin $ctx) { return }
        if (Reject-Bearer $ctx) { return }   # spec: every request carries the bearer token, health included
        Send-Json $ctx 200 @{ ok = $true; name = $ProviderName; protocolVersion = $ProtocolVersion }; return
    }
    if ($method -ne 'POST') { Send-Err $ctx 404 'bad-request' 'unknown endpoint'; return }
    if (Reject-Origin $ctx) { return }
    if (Reject-Bearer $ctx) { return }

    # Requests carry a DOI/URL/MR number; anything bigger (or of unknown length) is refused unread.
    $len = $ctx.Request.ContentLength64
    if ($len -lt 0 -or $len -gt $MaxHttpBody) { Send-Err $ctx 413 'bad-request' 'Request body too large'; return }
    try { $body = Read-Body $ctx } catch { Send-Err $ctx 400 'bad-request' 'Malformed request body'; return }

    switch ($path) {
        '/v1/fulltext' {
            $doi = $body.doi; $url = $body.url
            if (-not $doi -and -not $url) { Send-Err $ctx 400 'bad-request' 'At least one of doi or url is required'; return }
            Start-RoundTrip $ctx 'fulltext' @{ type = 'fetchFulltext'; doi = $doi; url = $url } $FetchTimeoutMs
        }
        '/v1/mathscinet/open' {
            if (-not $body.mrNumber) { Send-Err $ctx 400 'bad-request' 'mrNumber is required'; return }
            Start-RoundTrip $ctx 'mathscinet' @{ type = 'openMathSciNet'; mrNumber = $body.mrNumber } $MathTimeoutMs
        }
        default { Send-Err $ctx 404 'bad-request' 'unknown endpoint' }
    }
}

# Answers the parked HTTP exchange with the extension's reply $r.
function Complete-RoundTrip($slot, $r) {
    $ctx = $slot.Ctx
    if ($r.error) { Send-Err $ctx (Status-For $r.error) $r.error (Msg-Of $r); return }
    if ($slot.Kind -eq 'fulltext') {
        if (-not $r.path -or -not (Test-Path -LiteralPath $r.path -PathType Leaf) -or (Get-Item -LiteralPath $r.path).Length -eq 0) {
            Send-Err $ctx 404 'no-pdf-found' 'Provider returned no readable PDF path'; return
        }
        $out = @{ id = $r.id; path = $r.path }
        if ($r.sourceUrl) { $out['sourceUrl'] = $r.sourceUrl }
        Send-Json $ctx 200 $out
    } else {
        if (-not $r.action -or $null -eq $r.tabId) { Send-Err $ctx 500 'internal-error' 'Provider returned no tab action'; return }
        Send-Json $ctx 200 @{ action = $r.action; tabId = [int]$r.tabId }
    }
}

# Background runspace: blocking native-messaging read loop. Hands every reply
# (correlated by requestId) to the main loop. Import is served by a separate
# host (JabRefHost.ps1 / org.jabref.jabref, see ADR 0087), so messages without
# a requestId are ignored here.
$ReaderScript = {
    param($Sync)
    $stdin = [Console]::OpenStandardInput()
    function ReadFrame($s) {
        $head = New-Object byte[] 4; $n = 0
        while ($n -lt 4) { $r = $s.Read($head, $n, 4 - $n); if ($r -le 0) { return $null }; $n += $r }
        $len = [BitConverter]::ToInt32($head, 0); if ($len -le 0 -or $len -gt 1048576) { return $null }  # cap at 1 MiB
        $buf = New-Object byte[] $len; $n = 0
        while ($n -lt $len) { $r = $s.Read($buf, $n, $len - $n); if ($r -le 0) { return $null }; $n += $r }
        return [Text.Encoding]::UTF8.GetString($buf) | ConvertFrom-Json
    }
    try {
        while ($true) {
            $msg = ReadFrame $stdin
            if ($null -eq $msg) { break }           # stdin EOF: browser/extension gone
            if ($msg.PSObject.Properties.Name -contains 'requestId') {
                $Sync.Replies.Enqueue($msg); [void]$Sync.Signal.Release()
            }
        }
    } finally {
        $Sync.Done = $true; [void]$Sync.Signal.Release()   # main loop answers what is pending and exits
    }
}

function Main {
    $tf, $script:Bearer = Ensure-Token
    $script:Out = [Console]::OpenStandardOutput()
    # JABEXT_PORT (user env var) pins the port; only needed if HTTP.sys demands a
    # URL-ACL reservation (see below), which requires a fixed port to reserve.
    $port = if ($env:JABEXT_PORT) { [int]$env:JABEXT_PORT } else { Get-FreePort }

    # [FIDDLY] HttpListener goes through HTTP.sys, which may refuse Start() with
    # "Access is denied" when the prefix is not reserved for this user (netsh
    # http add urlacl). Verified on Windows 10 22H2: a plain, non-elevated user
    # binds http://127.0.0.1:<port>/ without any reservation (loopback prefixes
    # are exempt), so this is only a guard. The Java bridge sidesteps HTTP.sys
    # entirely (com.sun.net.httpserver binds a raw socket); a PS host could do
    # the same over a TcpListener if the guard ever fires in practice.
    $prefix = "http://127.0.0.1:$port/"
    $listener = [System.Net.HttpListener]::new()
    $listener.Prefixes.Add($prefix)
    try { $listener.Start() }
    catch [System.Net.HttpListenerException] {
        [Console]::Error.WriteLine("jabext_host: cannot listen on $prefix : $($_.Exception.Message)")
        if ($_.Exception.ErrorCode -eq 5) {            # ERROR_ACCESS_DENIED: URL-ACL missing
            [Console]::Error.WriteLine("jabext_host: HTTP.sys refused the prefix for this user. Pin a port and reserve it once (elevated prompt):")
            [Console]::Error.WriteLine("jabext_host:   setx JABEXT_PORT $port")
            [Console]::Error.WriteLine("jabext_host:   netsh http add urlacl url=http://127.0.0.1:$port/ user=$env:USERDOMAIN\$env:USERNAME")
            [Console]::Error.WriteLine("jabext_host: then restart the browser. See browser-bridge/README.md.")
        }
        exit 1
    }

    # start the NM reader on its own thread/runspace (BeginInvoke is async)
    $ps = [PowerShell]::Create()
    $ps.AddScript($ReaderScript).AddArgument($Sync) | Out-Null
    $async = $ps.BeginInvoke()

    New-Item -ItemType Directory -Force -Path $DiscoveryDir | Out-Null
    # Per-instance filename (keyed by port): concurrent hosts coexist as separate
    # providers instead of clobbering one shared file (JabRef enumerates every *.json).
    $discovery = Join-Path $DiscoveryDir "$ProviderName.$port.json"
    # Publish atomically (write temp, then replace) so JabRef never reads a partial file.
    $discoveryTmp = "$discovery.$PID.tmp"
    @{ name = $ProviderName; displayName = $DisplayName; port = $port
       tokenFile = $tf; protocolVersion = $ProtocolVersion } |
        ConvertTo-Json -Compress | Set-Content $discoveryTmp -NoNewline
    Move-Item -Force -Path $discoveryTmp -Destination $discovery

    try {
        # One thread, three event sources: a new HTTP request, a reply (or EOF)
        # from the reader, and the earliest timeout of a parked request.
        $nextCtx = $listener.GetContextAsync()
        $signal = $Sync.Signal.WaitAsync()
        while ($true) {
            $wait = -1
            foreach ($slot in $Pending.Values) {
                $ms = [int][Math]::Max(0, ($slot.Deadline - [DateTime]::UtcNow).TotalMilliseconds)
                if ($wait -lt 0 -or $ms -lt $wait) { $wait = $ms }
            }
            [void][System.Threading.Tasks.Task]::WaitAny([System.Threading.Tasks.Task[]]@($nextCtx, $signal), $wait)

            if ($nextCtx.IsCompleted) {
                $ctx = $nextCtx.Result
                $nextCtx = $listener.GetContextAsync()
                try { Handle-Context $ctx }
                catch { try { Send-Err $ctx 500 'internal-error' "$($_.Exception.Message)" } catch {} }
            }
            if ($signal.IsCompleted) { $signal = $Sync.Signal.WaitAsync() }
            $reply = $null
            while ($Sync.Replies.TryDequeue([ref]$reply)) {
                $slot = $Pending[$reply.requestId]
                if ($slot) { $Pending.Remove($reply.requestId); try { Complete-RoundTrip $slot $reply } catch {} }
            }
            $now = [DateTime]::UtcNow
            foreach ($rid in @($Pending.Keys)) {
                if ($Sync.Done) { try { Send-Err $Pending[$rid].Ctx 502 $Gone.error $Gone.message } catch {} }
                elseif ($Pending[$rid].Deadline -le $now) { try { Send-Err $Pending[$rid].Ctx 504 'timeout' 'provider fetch exceeded internal timeout' } catch {} }
                else { continue }
                $Pending.Remove($rid)
            }
            if ($Sync.Done) { break }
        }
    } finally {
        # The discovery file is unique to this instance (keyed by port), so removing it
        # on exit cannot strand another concurrently-running host.
        Remove-Item $discovery -ErrorAction SilentlyContinue
        if ($listener.IsListening) { $listener.Stop() }
        $ps.Dispose()
    }
}

Main
