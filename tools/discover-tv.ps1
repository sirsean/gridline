$ErrorActionPreference = 'Stop'
$config = Get-NetIPConfiguration | Where-Object { $_.IPv4DefaultGateway -and $_.NetAdapter.Status -eq 'Up' } | Select-Object -First 1
$localAddress = $config.IPv4Address.IPAddress
Write-Output "Discovery interface: $($config.InterfaceAlias), $localAddress"
$udp = New-Object System.Net.Sockets.UdpClient
try {
    $udp.Client.Bind((New-Object System.Net.IPEndPoint([System.Net.IPAddress]::Parse($localAddress), 0)))
    $udp.Client.ReceiveTimeout = 1000
    $request = "M-SEARCH * HTTP/1.1`r`nHOST: 239.255.255.250:1900`r`nMAN: `"ssdp:discover`"`r`nMX: 2`r`nST: ssdp:all`r`n`r`n"
    $bytes = [Text.Encoding]::ASCII.GetBytes($request)
    $destination = New-Object System.Net.IPEndPoint([System.Net.IPAddress]::Parse('239.255.255.250'), 1900)
    $null = $udp.Send($bytes, $bytes.Length, $destination)
    $found = @{}
    $deadline = [DateTime]::UtcNow.AddSeconds(7)
    while ([DateTime]::UtcNow -lt $deadline) {
        try {
            $source = New-Object System.Net.IPEndPoint([System.Net.IPAddress]::Any, 0)
            $reply = [Text.Encoding]::UTF8.GetString($udp.Receive([ref]$source))
            $location = [regex]::Match($reply, '(?im)^LOCATION:\s*(.+)$').Groups[1].Value.Trim()
            $key = "$($source.Address)|$location"
            if (-not $found.ContainsKey($key)) {
                $found[$key] = $true
                Write-Output "DEVICE $key"
                if ($location) {
                    try {
                        $uri = [Uri]$location
                        # Fetch only the description advertised by this same LAN device.
                        if ($uri.Host -eq $source.Address.ToString() -and $uri.Scheme -eq 'http') {
                            $description = Invoke-WebRequest -UseBasicParsing -Uri $uri -TimeoutSec 3
                            Write-Output $description.Content
                        }
                    } catch { Write-Output "Description unavailable: $($_.Exception.Message)" }
                }
            }
        } catch [System.Net.Sockets.SocketException] { }
    }
} finally { $udp.Close() }
