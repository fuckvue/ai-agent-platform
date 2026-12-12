// 游记和评论来自外部服务。保留可显示的正文格式，只复制允许的标签和属性。
var travelContentTags = new Set('a b blockquote br code del div em figcaption figure h1 h2 h3 h4 h5 h6 hr i img li ol p pre s span strong table tbody td th thead tr u ul'.split(' '));
var travelDiscardTags = new Set(['script', 'style', 'template', 'iframe', 'object', 'embed', 'svg', 'math']);

function travelContentUrl(value) {
    if (!value) return '';
    try {
        var url = new URL(value, window.location.href);
        return url.protocol === 'https:' || url.protocol === 'http:' ? url.href : '';
    } catch (error) {
        return '';
    }
}

function displayTravelContent(html, expandEmoji) {
    var source = document.createElement('template');
    source.innerHTML = String(html == null ? '' : html);
    var output = document.createElement('div');
    function copyChildren(from, to) {
        for (var child of from.childNodes) {
            if (child.nodeType === Node.TEXT_NODE) {
                if (expandEmoji) {
                    appendCommentText(to, child.textContent);
                } else {
                    to.appendChild(document.createTextNode(child.textContent));
                }
                continue;
            }
            if (child.nodeType !== Node.ELEMENT_NODE || child.namespaceURI !== 'http://www.w3.org/1999/xhtml') continue;
            var tag = child.localName;
            if (travelDiscardTags.has(tag)) continue;
            if (!travelContentTags.has(tag)) {
                copyChildren(child, to);
                continue;
            }
            var element = document.createElement(tag);
            if (tag === 'img' || tag === 'a') {
                var attribute = tag === 'img' ? 'src' : 'href';
                var url = travelContentUrl(child.getAttribute(attribute));
                if (url) element.setAttribute(attribute, url);
                if (tag === 'img') {
                    if (!url) continue;
                    element.alt = child.getAttribute('alt') || '';
                    element.loading = 'lazy';
                    if (child.classList.contains('cmt-img')) element.className = 'cmt-img';
                    if (child.getAttribute('width') === '28') element.width = 28;
                }
            }
            copyChildren(child, element);
            to.appendChild(element);
        }
    }
    copyChildren(source.content, output);
    return output.innerHTML;
}

function appendCommentText(parent, text) {
    var tokens = text.split(/(\([\u4e00-\u9fa5A-Za-z]+\))/g);
    tokens.forEach(function (token, index) {
        var url = index % 2 === 1 && typeof EMOJI_MAP !== 'undefined' && travelContentUrl(EMOJI_MAP[token]);
        if (!url) {
            parent.appendChild(document.createTextNode(token));
            return;
        }
        var image = document.createElement('img');
        image.src = url;
        image.alt = token;
        image.width = 28;
        parent.appendChild(image);
    });
}

var vue = new Vue({
    el: "#app",
    data: {
        param: {},
        detailStatus: '正在加载游记…',
        detailLoaded: false,
        page: {},
        content: {}, //内容
        detail: {
            coverUrl: "",
            author: {},
            dest: {}
        },
        dest: {},
        toasts: [],
        strategies: [],
        comments: [],
        travels: []
    },
    methods: {
        displayContent: displayTravelContent,
        //表情处理-列表
        emotionClick: function (e) {
            e.stopPropagation();
            $('#_js_replyExpression').show();
        },
        //表情处理-单项
        emojiitemClick: function (e) {
            $('._j_replyarea').val($('._j_replyarea').val() + '(' + $(e.currentTarget).attr('title') + ')')
        },
        //表情页签
        faceTabClick: function (e) {
            e.stopPropagation();
            $('._j_face_tab').removeClass('cur');
            $(e.currentTarget).addClass('cur');
            $('.art_newface').addClass('hide');
            $('.art_newface').eq($(e.currentTarget).index()).removeClass('hide');
        },
        //表情页签-下一页
        newtabNext: function (e) {
            e.stopPropagation();
            if (!$(e.currentTarget).hasClass('disabled')) {
                $(e.currentTarget).addClass('disabled')
                $('.newtab-prev').removeClass('disabled')
                $('._j_switch_container').css('left', '-324px');
            }
        },
        //表情页签-上一页
        newtabPrev: function (e) {
            e.stopPropagation();
            if (!$(e.currentTarget).hasClass('disabled')) {
                $(e.currentTarget).addClass('disabled')
                $('.newtab-next').removeClass('disabled')
                $('._j_switch_container').css('left', '0');

            }
        },
        //回复
        toComment: function (nickname, refId) {
            $("#commentTpye").val(1);
            $("#refCommentId").val(refId);
            $("#commentContent").focus();
            $("#commentContent").attr("placeholder", "回复：" + nickname);

        },
        //评论添加
        commentAdd: function (e) {

            if (!this.detailLoaded) return;
            var content = $("#commentContent").val().trim();
            if (!content) {
                popup("评论不能为空");
                return;
            }
            var param = {};
            param.travelId = vue.detail.id;
            param.travelTitle = vue.detail.title;
            param.content = displayTravelContent(content, true);

            param.type = $("#commentTpye").val();

            if (param.type == 1) {
                param["refComment.id"] = $("#refCommentId").val();
            } else {
                param["refComment.id"] = "";
            }

            $("#commentTpye").val(0);
            $("#refCommentId").val("");

            ajaxPost("comment", "/travels/comments/save", param, function (data) {
                $("#commentContent").val("");
                $("#commentContent").attr("placeholder", "");

                vue.queryComments(param.travelId);
            })
        },
        //评论查询
        queryComments: function (travelId) {
            travelId = travelId || getParams().id;
            //游记评论不分页
            ajaxGet("comment", "/travels/comments/query", {travelId: travelId}, function (data) {
                vue.comments = Array.isArray(data.data) ? data.data : [];
            })
        },

        //游记明细
        queryDetail: function () {
            //游记
            ajaxGet("article", "/travels/detail", {id: this.param.id}, function (data) {
                if (!data.data) {
                    vue.detailStatus = '这篇游记不存在或已被删除。';
                    return;
                }
                vue.detail = Object.assign({author: {}, dest: {}}, data.data, {
                    author: data.data.author || {}, dest: data.data.dest || {}
                });
                // 没有正文时给空对象，避免模板 content.content 抛错把整页渲染打断
                vue.content = data.data.content || {content: ""};
                vue.detailLoaded = true;
                vue.queryComments(vue.detail.id);
                vue.param.destId = vue.detail.destId || vue.detail.dest.id;
                if (vue.param.destId) {
                    vue.queryToasts();
                    vue.queryStrViewnnumTop3();
                    vue.queryTravelViewnnumTop3();
                }
            }, function () {
                vue.detailStatus = '游记加载失败，请刷新后重试。';
            });
        },
        //吐司
        queryToasts: function () {
            ajaxGet("article", "/destinations/toasts", {destId: this.param.destId}, function (data) {
                // toasts 为空时 pop() 返回 undefined，会让模板 dest.id 抛错导致整页空白
                var list = Array.isArray(data.data) ? data.data.slice() : [];
                vue.dest = list.length ? list.pop() : {};
                vue.toasts = list;
            })
        },
        //攻略点击量前3
        queryStrViewnnumTop3: function () {
            ajaxGet("article", "/destinations/strategies/viewnnumTop3", {destId: this.param.destId}, function (data) {
                vue.strategies = Array.isArray(data.data) ? data.data : [];
            });
        },
        //游记点击量前3
        queryTravelViewnnumTop3: function () {
            ajaxGet("article", "/destinations/travels/viewnnumTop3", {destId: this.param.destId}, function (data) {
                vue.travels = Array.isArray(data.data) ? data.data : [];
            })
        }
    },
    filters: {
        dateFormat: function (date) {
            return dateFormat(date, "YYYY-MM-DD")
        }
    },
    mounted: function () {
        this.param = getParams();
        if (!/^\d+$/.test(this.param.id || '')) {
            this.detailStatus = '游记链接缺少有效编号。';
            return;
        }
        this.queryDetail();
    }
});

