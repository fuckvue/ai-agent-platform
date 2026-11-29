# 顶部用户区：头像/昵称跟随登录用户，去掉重复的退出，个人资料指向个人设置页
$w = "G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp"
$idx = "$w\index.html"
$h = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)

$old = @'
                        <li>
                            <a data-toggle="dropdown" href="#">
                                <img alt="Jason's Photo" class="nav-user-photo" src="/assets/avatars/avatar.jpg"/>
                                <span class="user-info">
									<small>欢迎光临</small>
									 jay.liu
								</span>

                                <i class="icon-caret-down"></i>
                            </a>


                            <ul class="user-menu pull-right dropdown-menu dropdown-yellow dropdown-caret dropdown-close">
                                <li><a class="iframeurl" href="javascript:void(0)" name="Systems.html" title="系统设置"><i
                                        class="icon-cog"></i>网站设置</a></li>
                                <li><a class="iframeurl" href="javascript:void(0)" name="admin_info.html"
                                       title="个人信息"><i class="icon-user"></i> <span id="mgrUser" style="font-size:12px"></span> <a href="javascript:;" id="mgrLogout" style="font-size:12px;color:#ff9d00">退出</a>个人资料</a></li>
                                <li class="divider"></li>
                                <li><a href="javascript:ovid(0)" id="Exit_system"><i class="icon-off"></i>退出</a></li>
                            </ul>
                        </li>
'@

$new = @'
                        <li>
                            <a data-toggle="dropdown" href="#">
                                <img id="mgrAvatar" alt="avatar" class="nav-user-photo"
                                     src="/images/default/1f178a82b9014a906c391118a1773912b31bee14.png"/>
                                <span class="user-info">
                                    <small>欢迎光临</small>
                                    <span id="mgrUserName">加载中</span>
                                </span>
                                <i class="icon-caret-down"></i>
                            </a>

                            <ul class="user-menu pull-right dropdown-menu dropdown-yellow dropdown-caret dropdown-close">
                                <li><a class="iframeurl" href="javascript:void(0)"
                                       name="/views/system/profile.html" title="个人资料"><i class="icon-user"></i>个人资料</a></li>
                                <li><a class="iframeurl" href="javascript:void(0)"
                                       name="/views/system/refresh.html" title="系统自检"><i class="icon-cog"></i>系统自检</a></li>
                                <li class="divider"></li>
                                <li><a href="javascript:void(0)" id="mgrLogout"><i class="icon-off"></i>退出</a></li>
                            </ul>
                        </li>
'@

if ($h.Contains($old)) {
    $h = $h.Replace($old, $new)
    Write-Output "顶部用户区已替换"
} else {
    Write-Output "未匹配到原始块（可能已被改过）"
}

# 替换退出脚本：填充昵称/头像 + 退出
$script = @'
    <script>
        $(function () {
            var DEFAULT_AVATAR = '/images/default/1f178a82b9014a906c391118a1773912b31bee14.png';
            function readCookie(name) {
                var m = document.cookie.match(new RegExp('(^|;\\s*)' + name + '=([^;]*)'));
                return m ? decodeURIComponent(m[2]) : '';
            }
            var u = {};
            try { u = JSON.parse(readCookie('user') || '{}'); } catch (e) { u = {}; }
            $('#mgrUserName').text(u.nickname || u.phone || '未登录');
            $('#mgrAvatar').attr('src', u.headImgUrl && u.headImgUrl !== '/images/default.jpg' ? u.headImgUrl : DEFAULT_AVATAR);
            $('#mgrAvatar').on('error', function () { this.src = DEFAULT_AVATAR; this.onerror = null; });

            $('#mgrLogout').on('click', function () {
                document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                location.replace('/login.html');
            });
        });
    </script>
</body>
'@

# 清掉之前插入的旧脚本
$h = [regex]::Replace($h, '(?s)<script>\s*\$\(function \(\) \{\s*try \{\s*var m = document\.cookie\.match.*?</script>\s*</body>', '')
$h = [regex]::Replace($h, '(?s)<script id="mgr-logout-script">.*?</script>\s*</body>', '')
$h = $h.Replace('</body>', $script)
[System.IO.File]::WriteAllText($idx, $h, (New-Object System.Text.UTF8Encoding($false)))
Write-Output ("昵称占位: " + ($h -match 'mgrUserName'))
Write-Output ("头像占位: " + ($h -match 'mgrAvatar'))
Write-Output ("退出 id: " + ([regex]::Matches($h, 'id="mgrLogout"').Count))
