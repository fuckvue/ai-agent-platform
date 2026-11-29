# 运营端：顶部用户信息脚本 + 菜单按角色分级
$w = "G:\北大青鸟\微服务代码2\trip_cloud_52\trip-mgr-website-82\src\main\webapp"
$idx = "$w\index.html"
$h = [System.IO.File]::ReadAllText($idx, [System.Text.Encoding]::UTF8)

# 清掉旧的同功能脚本，避免重复
$h = [regex]::Replace($h, '(?s)<script>\s*\$\(function \(\) \{\s*var DEFAULT_AVATAR.*?</script>', '')
$h = [regex]::Replace($h, '(?s)<script id="mgr-menu-guard">.*?</script>', '')

$script = @'
    <script id="mgr-menu-guard">
        $(function () {
            var DEFAULT_AVATAR = '/images/default/1f178a82b9014a906c391118a1773912b31bee14.png';
            function readCookie(name) {
                var m = document.cookie.match(new RegExp('(^|;\\s*)' + name + '=([^;]*)'));
                return m ? decodeURIComponent(m[2]) : '';
            }
            var u = {};
            try { u = JSON.parse(readCookie('user') || '{}'); } catch (e) { u = {}; }
            var level = parseInt(u.level || 0, 10) || 0;

            // 顶部：昵称 + 头像
            $('#mgrUserName').text(u.nickname || u.phone || '未登录');
            var av = u.headImgUrl || '';
            if (!av || av === '/images/default.jpg') { av = DEFAULT_AVATAR; }
            $('#mgrAvatar').attr('src', av);
            $('#mgrAvatar').on('error', function () { this.src = DEFAULT_AVATAR; this.onerror = null; });

            // 退出
            $('#mgrLogout').on('click', function () {
                document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
                location.replace('/login.html');
            });

            // 菜单分级：普通用户只看个人设置；运营看内容管理；管理员全开
            var rule = {
                '目的地管理': 11,
                '攻略管理': 11,
                '游记管理': 11,
                '评论管理': 11,
                '广告管理': 1000,
                '系统管理': 0
            };
            $('.menu_dropdown > ul > li').each(function () {
                var li = $(this);
                var text = li.find('> a .menu-text').text().trim();
                if (!text) { return; }
                var need = rule.hasOwnProperty(text) ? rule[text] : 0;
                if (level < need) { li.hide(); }
            });

            // 系统管理子项：配置刷新/数据管理 仅管理员
            $('.menu_dropdown a.iframeurl').each(function () {
                var a = $(this);
                var title = (a.attr('title') || '').trim();
                if ((title === '配置刷新' || title === '数据管理') && level < 1000) {
                    a.closest('li').hide();
                }
            });

            // 侧边加一行身份提示
            if ($('#mgrRoleTip').length === 0) {
                var role = level >= 1000 ? '管理员' : (level >= 11 ? '运营' : '普通用户');
                $('.menu_dropdown').append('<div id="mgrRoleTip" style="padding:10px 12px;color:#999;font-size:12px">当前身份：' + role + '（level ' + level + '）</div>');
            }
        });
    </script>
'@

if ($h -notmatch 'id="mgr-menu-guard"') {
    $h = $h.Replace('</body>', $script + "`r`n</body>")
    [System.IO.File]::WriteAllText($idx, $h, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output "菜单分级脚本已插入"
} else {
    Write-Output "已存在，跳过"
}
Write-Output ("校验: " + ($h -match 'mgr-menu-guard'))
