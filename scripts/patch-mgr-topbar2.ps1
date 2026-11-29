# 按行号替换顶部用户区（原块的空白/缩进不固定，按结构定位更稳）
$w = "G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp"
$idx = "$w\index.html"
$lines = [System.IO.File]::ReadAllLines($idx, [System.Text.Encoding]::UTF8)

$hit = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -match 'jay\.liu') { $hit = $i; break }
}
if ($hit -lt 0) { Write-Output "找不到 jay.liu"; exit 1 }

# 向上找 <li>
$start = $hit
while ($start -gt 0 -and $lines[$start] -notmatch '^\s*<li>\s*$') { $start-- }
# 向下找 </ul> 再找 </li>
$ulEnd = $hit
while ($ulEnd -lt $lines.Count -and $lines[$ulEnd] -notmatch '^\s*</ul>\s*$') { $ulEnd++ }
$end = $ulEnd
while ($end -lt $lines.Count -and $lines[$end] -notmatch '^\s*</li>\s*$') { $end++ }

Write-Output ("替换行: " + ($start + 1) + " ~ " + ($end + 1))

$new = @(
    '                        <li>',
    '                            <a data-toggle="dropdown" href="#">',
    '                                <img id="mgrAvatar" alt="avatar" class="nav-user-photo"',
    '                                     src="/images/default/1f178a82b9014a906c391118a1773912b31bee14.png"/>',
    '                                <span class="user-info">',
    '                                    <small>欢迎光临</small>',
    '                                    <span id="mgrUserName">加载中</span>',
    '                                </span>',
    '                                <i class="icon-caret-down"></i>',
    '                            </a>',
    '',
    '                            <ul class="user-menu pull-right dropdown-menu dropdown-yellow dropdown-caret dropdown-close">',
    '                                <li><a class="iframeurl" href="javascript:void(0)"',
    '                                       name="/views/system/profile.html" title="个人资料"><i class="icon-user"></i>个人资料</a></li>',
    '                                <li><a class="iframeurl" href="javascript:void(0)"',
    '                                       name="/views/system/refresh.html" title="系统自检"><i class="icon-cog"></i>系统自检</a></li>',
    '                                <li class="divider"></li>',
    '                                <li><a href="javascript:void(0)" id="mgrLogout"><i class="icon-off"></i>退出</a></li>',
    '                            </ul>',
    '                        </li>'
)

$before = $lines[0..($start - 1)]
$after = $lines[($end + 1)..($lines.Count - 1)]
$newLines = $before + $new + $after

$script = @(
    '    <script>',
    '        $(function () {',
    "            var DEFAULT_AVATAR = '/images/default/1f178a82b9014a906c391118a1773912b31bee14.png';",
    '            function readCookie(name) {',
    "                var m = document.cookie.match(new RegExp('(^|;\\s*)' + name + '=([^;]*)'));",
    "                return m ? decodeURIComponent(m[2]) : '';",
    '            }',
    '            var u = {};',
    "            try { u = JSON.parse(readCookie('user') || '{}'); } catch (e) { u = {}; }",
    "            $('#mgrUserName').text(u.nickname || u.phone || '未登录');",
    "            var av = u.headImgUrl || '';",
    "            if (!av || av === '/images/default.jpg') { av = DEFAULT_AVATAR; }",
    "            $('#mgrAvatar').attr('src', av);",
    "            $('#mgrAvatar').on('error', function () { this.src = DEFAULT_AVATAR; this.onerror = null; });",
    '',
    "            $('#mgrLogout').on('click', function () {",
    "                document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';",
    "                document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';",
    "                location.replace('/login.html');",
    '            });',
    '        });',
    '    </script>',
    '</body>'
)

# 去掉旧脚本再追加新脚本
$text = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)
$text = [regex]::Replace($text, '(?s)<script>\s*\$\(function \(\) \{\s*var DEFAULT_AVATAR.*?</script>\s*</body>', '')
$text = [regex]::Replace($text, '(?s)<script id="mgr-logout-script">.*?</script>\s*</body>', '')
$text = $text.Replace('</body>', ($script -join "`r`n"))

# 先把行替换结果写回，再叠加脚本
$tmp = $newLines -join "`r`n"
[System.IO.File]::WriteAllText($idx, $tmp, (New-Object System.Text.UTF8Encoding($false)))
$text2 = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)
$text2 = [regex]::Replace($text2, '(?s)<script>\s*\$\(function \(\) \{\s*var DEFAULT_AVATAR.*?</script>\s*</body>', '')
$text2 = $text2.Replace('</body>', ($script -join "`r`n"))
[System.IO.File]::WriteAllText($idx, $text2, (New-Object System.Text.UTF8Encoding($false)))

Write-Output ("mgrUserName: " + ($text2 -match 'mgrUserName'))
Write-Output ("mgrAvatar: " + ($text2 -match 'mgrAvatar'))
Write-Output ("mgrLogout 次数: " + ([regex]::Matches($text2, 'id="mgrLogout"').Count))
Write-Output ("残留 jay.liu: " + ($text2 -match 'jay\.liu'))
