var vue = Vue.createApp({
    data: function () {
        return {
            origin: {},          // 服务端当前值（撤销时还原到这里）
            form: {},            // 正在编辑的值
            pwd: {old: '', new: '', confirm: ''},
            avatars: [],
            users: [],
            newUser: {phone: '', nickname: '', password: '1111', level: 11},
            defaultAvatar: "/images/default/1f178a82b9014a906c391118a1773912b31bee14.png"
        };
    },
    computed: {
        // 头像地址兜底：库里可能是 /images/default.jpg 这种不存在的路径
        avatarSrc: function () {
            var a = this.form.headImgUrl || '';
            if (!a || a === '/images/default.jpg') { return this.defaultAvatar; }
            return a;
        },
        isAdmin: function () {
            return this.form && this.form.level >= 1000;
        },
        roleName: function () {
            var l = this.form.level;
            if (l >= 1000) return "管理员（level " + l + "）";
            if (l >= 11) return "运营（level " + l + "）";
            return "普通用户（level " + (l === undefined ? '-' : l) + "）";
        },
        // 表单和服务端值不一致时提示
        dirty: function () {
            var a = this.origin, b = this.form;
            return (a.nickname || '') !== (b.nickname || '') || (a.headImgUrl || '') !== (b.headImgUrl || '');
        }
    },
    methods: {
        avatarError: function (e) {
            e.target.src = this.defaultAvatar;
            e.target.onerror = null;
        },
        loadProfile: function () {
            ajaxGet("users", "/user/profile", {}, function (resp) {
                var u = resp.data || {};
                vue.origin = JSON.parse(JSON.stringify(u));
                vue.form = JSON.parse(JSON.stringify(u));
                if (vue.isAdmin) {
                    vue.loadUsers();
                }
            });
        },
        // 只改本地，不落库
        pickAvatar: function (a) {
            this.form.headImgUrl = a;
        },
        // 撤销：还原成服务端当前值
        reset: function () {
            this.form = JSON.parse(JSON.stringify(this.origin));
            layer.msg('已撤销所有修改');
        },
        save: function () {
            if (!this.form.nickname || !this.form.nickname.trim()) {
                layer.msg('昵称不能为空');
                return;
            }
            if (!this.dirty) {
                layer.msg('没有需要保存的修改');
                return;
            }
            ajaxPost("users", "/user/profile/update", {
                nickname: this.form.nickname,
                headImgUrl: this.form.headImgUrl
            }, function () {
                // 保存成功后把服务端值同步过来，撤销点就回到这里
                vue.origin = JSON.parse(JSON.stringify(vue.form));
                layer.msg('保存成功');
                AdminSession.saveUser(vue.form);
                window.top.dispatchEvent(new CustomEvent('admin-profile-updated'));
            });
        },
        changePwd: function () {
            if (!this.pwd.old || !this.pwd.new) {
                layer.msg('请填写原密码和新密码');
                return;
            }
            if (this.pwd.new !== this.pwd.confirm) {
                layer.msg('两次输入的新密码不一致');
                return;
            }
            if (this.pwd.new.length < 4) {
                layer.msg('新密码至少 4 位');
                return;
            }
            ajaxPost("users", "/user/password/change", {
                oldPassword: this.pwd.old,
                newPassword: this.pwd.new
            }, function () {
                // 改密成功后旧会话已失效：提示 2 秒后自动回登录页
                layer.msg('密码已修改，请用新密码重新登录', {icon: 1, time: 2000});
                setTimeout(function () { vue.logout(); }, 2000);
            });
        },

        // ---------------- 管理员：用户管理 ----------------
        loadUsers: function () {
            ajaxPost("users", "/user/admin/list", {current: 1, size: 50}, function (resp) {
                vue.users = resp.data || [];
            });
        },
        createUser: function () {
            if (!/^\d{11}$/.test(this.newUser.phone)) {
                layer.msg('手机号需为 11 位数字');
                return;
            }
            ajaxPost("users", "/user/admin/create", {
                phone: this.newUser.phone,
                nickname: this.newUser.nickname || this.newUser.phone,
                password: this.newUser.password || '1111',
                level: this.newUser.level
            }, function () {
                layer.msg('新增成功');
                vue.newUser = {phone: '', nickname: '', password: '1111', level: 11};
                vue.loadUsers();
            });
        },
        deleteUser: function (u) {
            layer.confirm('确定删除用户「' + u.nickname + '」？', {icon: 3, title: '提示'}, function (i) {
                layer.close(i);
                ajaxPost("users", "/user/admin/delete/" + u.id, {}, function () {
                    layer.msg('已删除');
                    vue.loadUsers();
                });
            });
        },

        // 退出登录：清 cookie 回登录页
        logout: function () {
            // 这个页面没引 js-cookie，直接用过期的 document.cookie 清掉
            document.cookie = 'token=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
            document.cookie = 'user=;path=/;expires=Thu, 01 Jan 1970 00:00:00 GMT';
            top.location.href = '/login.html';
        }
    },
    mounted: function () {
        // 内置头像（两个站点都有同名文件）
        this.avatars = [
            '/images/default/1f178a82b9014a906c391118a1773912b31bee14.png',
            '/images/default/42a98226cffc1e17d7e3214d4690f603738de96a.png',
            '/images/default/0824ab18972bd407440480b671899e510eb309bd.jpg',
            '/images/default/0bd162d9f2d3572cc08ce2698113632762d0c31d.jpg',
            '/images/default/2fdda3cc7cd98d10a5baf5262b3fb80e7bec90bf.jpg',
            '/images/default/35a85edf8db1cb13848fdb06dd54564e93584bc5.jpg',
            '/images/default/37d12f2eb9389b5068bd867a8f35e5dde7116e53.jpg',
            '/images/default/3bf33a87e950352a0b2696185f43fbf2b2118b5f.jpg'
        ];
        this.loadProfile();
    }
}).mount("#app");
