(function () {
  "use strict";
  function readCookie(name) {
    var entry = document.cookie.split(/;\s*/).find(function (item) {
      return item.indexOf(name + "=") === 0;
    });
    if (!entry) return "";
    try {
      return decodeURIComponent(entry.slice(name.length + 1));
    } catch (error) {
      return "";
    }
  }
  function writeCookie(name, value) {
    document.cookie =
      name +
      "=" +
      encodeURIComponent(value) +
      ";path=/;max-age=86400;SameSite=Lax" +
      (location.protocol === "https:" ? ";Secure" : "");
  }
  function clearSession() {
    ["token", "user"].forEach(function (name) {
      document.cookie = name + "=;path=/;max-age=0;SameSite=Lax";
    });
  }
  var gateway = new URL(location.href);
  gateway.port = "9999";
  gateway.pathname = "/";
  var website = new URL(location.href);
  website.port = location.protocol === "https:" ? "443" : "80";
  website.pathname = "/";
  website.search = "";
  website.hash = "";
  window.AdminSession = {
    gateway: gateway.origin,
    website: website.href,
    token: function () {
      return readCookie("token");
    },
    user: function () {
      try {
        var user = JSON.parse(readCookie("user") || "{}");
        return user && typeof user === "object" ? user : {};
      } catch (error) {
        return {};
      }
    },
    save: function (token, user) {
      writeCookie("token", token);
      writeCookie("user", JSON.stringify(user || {}));
    },
    saveUser: function (user) {
      writeCookie("user", JSON.stringify(user));
    },
    clear: clearSession,
    request: async function (url, options) {
      var settings = Object.assign({}, options);
      settings.headers = Object.assign(
        { token: readCookie("token") },
        settings.headers,
      );
      var controller = new AbortController();
      settings.signal = controller.signal;
      var timer = setTimeout(function () {
        controller.abort();
      }, 10000);
      try {
        var response = await fetch(gateway.origin + url, settings);
        if (response.status === 401 && url !== "/users/user/login") {
          clearSession();
          window.top.location.replace("/login.html");
          throw new Error("登录已过期，请重新登录");
        }
        if (!response.ok)
          throw new Error("服务请求失败（" + response.status + "）");
        var result = await response.json();
        if (
          result &&
          (result.code === 401 || result.code === 505) &&
          url !== "/users/user/login"
        ) {
          clearSession();
          window.top.location.replace("/login.html");
          throw new Error("登录已过期，请重新登录");
        }
        if (!result || result.code !== 200)
          throw new Error((result && result.msg) || "服务暂不可用");
        return result.data;
      } finally {
        clearTimeout(timer);
      }
    },
  };
})();
