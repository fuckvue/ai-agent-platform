(function () {
  "use strict";
  var form = document.getElementById("loginForm");
  var button = document.getElementById("loginBtn");
  var message = document.getElementById("msg");
  document.getElementById("websiteLink").href = AdminSession.website;
  form.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (button.disabled) return;
    var username = form.elements.username.value.trim();
    var password = form.elements.password.value;
    if (!username || !password) {
      message.textContent = "请输入账号和密码";
      return;
    }
    button.disabled = true;
    button.textContent = "登录中…";
    message.textContent = "";
    try {
      var data = await AdminSession.request("/users/user/login", {
        method: "POST",
        body: new URLSearchParams({ username: username, password: password }),
      });
      if (!data || !data.token) throw new Error("登录失败，请检查账号和密码");
      AdminSession.save(data.token, data.user);
      location.replace("/index.html");
    } catch (error) {
      message.textContent =
        error.name === "AbortError"
          ? "请求超时，请稍后重试"
          : error.message === "Failed to fetch"
            ? "无法连接登录服务，请检查服务是否已启动"
            : error.message;
    } finally {
      button.disabled = false;
      button.textContent = "登录";
    }
  });
})();
