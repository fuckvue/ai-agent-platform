(function () {
  "use strict";

  window.layer = layui.layer;
  window.laydate = layui.laydate;

  if (!AdminSession.token() || AdminSession.token() === "token") {
    window.top.location.replace("/login.html");
    return;
  }

  // Keep dialogs usable inside the workspace iframe and on narrow screens.
  var openLayer = layer.open;
  layer.open = function (options) {
    var settings = Object.assign({}, options);
    if (Array.isArray(settings.area)) {
      settings.area = settings.area.map(function (size, index) {
        var limit = (index === 0 ? window.innerWidth : window.innerHeight) - 32;
        return /^\d+px$/.test(size)
          ? Math.min(parseInt(size, 10), limit) + "px"
          : size;
      });
    }
    return openLayer.call(layer, settings);
  };

  $(document).ajaxSend(function (event, xhr, settings) {
    if (settings.url.indexOf(AdminSession.gateway + "/") === 0) {
      xhr.setRequestHeader("token", AdminSession.token());
    }
  });
  $(document).ajaxComplete(function (event, xhr, settings) {
    if (settings.url.indexOf(AdminSession.gateway + "/") !== 0) return;
    if (
      xhr.status === 401 ||
      (xhr.responseJSON &&
        (xhr.responseJSON.code === 401 || xhr.responseJSON.code === 505))
    ) {
      AdminSession.clear();
      window.top.location.replace("/login.html");
    }
  });
  $(document).on("keydown", "#keyword", function (event) {
    if (event.key === "Enter") {
      event.preventDefault();
      $(".btn_search").first().click();
    }
  });
})();
