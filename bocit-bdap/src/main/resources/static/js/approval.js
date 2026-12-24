// A request ID belongs to a specific rendered version, including retries.
var approval = (function () {
    var keys = {};
    var busy = false;
    var base = ctx + "bdap/bdapApp/";
    var storageKey = "bocit.approval.tracked.v1";
    var labels = {
        DONE: {text: "成功", cls: "label-primary"},
        PENDING: {text: "待查", cls: "label-warning"},
        MANUAL: {text: "人工", cls: "label-danger"},
        REJECTED: {text: "拒绝", cls: "label-default"},
        UNKNOWN: {text: "待核对", cls: "label-warning"}
    };

    function escapeHtml(text) {
        return String(text == null ? "" : text)
            .replace(/&/g, "&amp;")
            .replace(/</g, "&lt;")
            .replace(/>/g, "&gt;")
            .replace(/"/g, "&quot;")
            .replace(/'/g, "&#39;");
    }

    function operation(key) {
        if (!keys[key]) keys[key] = window.crypto.randomUUID();
        return keys[key];
    }

    function snapshot(row, action) {
        return {appId: row.id, taskId: row.taskId, version: row.version,
            requestId: operation([action, row.id, row.version, row.taskId].join("/"))};
    }

    function loadTracked() {
        try {
            var raw = window.sessionStorage && window.sessionStorage.getItem(storageKey);
            var parsed = raw ? JSON.parse(raw) : [];
            return Array.isArray(parsed) ? parsed : [];
        } catch (e) {
            return [];
        }
    }

    function saveTracked(list) {
        try {
            if (window.sessionStorage) {
                window.sessionStorage.setItem(storageKey, JSON.stringify(list.slice(0, 20)));
            }
        } catch (e) {}
    }

    function remember(entry) {
        if (!entry || !entry.requestId) return;
        var list = loadTracked().filter(function (x) { return x.requestId !== entry.requestId; });
        if (entry.state !== "DONE") {
            list.unshift({
                requestId: entry.requestId,
                appId: entry.appId || null,
                action: entry.action || "",
                state: entry.state || "PENDING",
                message: entry.message || "",
                updatedAt: new Date().toISOString()
            });
        }
        saveTracked(list);
        renderTrackedPanel();
    }

    function panelHost() {
        var table = $("#bootstrap-table").closest(".select-table");
        if (table.length) return {el: table, mode: "before"};
        var container = $(".container-div").first();
        if (container.length) return {el: container, mode: "prepend"};
        return {el: $("body"), mode: "prepend"};
    }

    function mountPanel(id, html) {
        var existing = $("#" + id);
        if (existing.length) {
            existing.replaceWith(html);
            return;
        }
        var host = panelHost();
        if (host.mode === "before") host.el.before(html);
        else host.el.prepend(html);
    }

    function badge(state) {
        var info = labels[state] || labels.UNKNOWN;
        return '<span class="label ' + info.cls + '">' + info.text + "</span>";
    }

    function queryStatus(id, onResult) {
        return $.getJSON(base + "recovery/" + encodeURIComponent(id)).done(function (result) {
            if (result && result.code === 0 && result.data) {
                var row = result.data;
                var st = row.state === "DONE" ? "DONE" : (row.state === "MANUAL" ? "MANUAL" : "PENDING");
                remember({
                    requestId: id,
                    appId: row.app_id,
                    state: st,
                    message: st === "DONE" ? "对账完成，操作已生效"
                        : (st === "MANUAL" ? "需管理员人工核对" : "仍在对账中，请稍后刷新")
                });
                if (onResult) onResult({ok: true, state: st, row: row});
            } else {
                var msg = (result && result.msg) ? result.msg : "无法获取操作状态";
                if (onResult) onResult({ok: false, state: "UNKNOWN", msg: msg});
            }
        }).fail(function () {
            if (onResult) onResult({ok: false, state: "UNKNOWN", msg: "暂时无法查询进度"});
        });
    }

    function renderTrackedPanel() {
        var list = loadTracked();
        if (!list.length) {
            $("#approval-tracked-panel").remove();
            return;
        }
        var rowsHtml = list.map(function (item) {
            var appLabel = item.appId ? ("申请 #" + escapeHtml(item.appId)) : "待核对申请";
            return '<tr data-tracked-request="' + escapeHtml(item.requestId) + '" data-state="' + escapeHtml(item.state) + '">' +
                "<td>" + appLabel + "</td>" +
                '<td><code>' + escapeHtml(item.requestId) + "</code></td>" +
                '<td class="tracked-state">' + badge(item.state) + "</td>" +
                '<td class="tracked-msg">' + escapeHtml(item.message) + "</td>" +
                '<td><button type="button" class="btn btn-xs btn-info" onclick="approval.checkTracked(\'' +
                escapeHtml(item.requestId) + '\')">查原号进度</button></td>' +
                "</tr>";
        }).join("");
        var html = '<div id="approval-tracked-panel" class="alert alert-warning" style="margin:10px 0;background:#fffbe6;border-color:#ffe58f;color:#333;">' +
            '<div><strong>待核对操作号（仅查原号，不重复提交）</strong></div>' +
            '<table class="table table-condensed" style="margin:6px 0 0 0;"><thead><tr>' +
            "<th>申请</th><th>原操作号</th><th>状态</th><th>说明</th><th>操作</th>" +
            "</tr></thead><tbody>" + rowsHtml + "</tbody></table></div>";
        mountPanel("approval-tracked-panel", html);
    }

    function checkTracked(id) {
        queryStatus(id, function (res) {
            if (res.ok && res.state === "DONE") {
                if ($.modal && $.modal.msgSuccess) $.modal.msgSuccess("操作号 " + id + " 已生效");
                if ($.table && $("#bootstrap-table").length) $.table.refresh();
            } else if (!res.ok) {
                var tr = $('tr[data-tracked-request="' + id + '"]');
                if (tr.length) tr.find(".tracked-msg").text(res.msg);
            }
        });
    }

    function follow(id, done, remaining, meta) {
        // Only poll the accepted command. Never replay a form with a new request ID.
        remember({requestId: id, appId: meta && meta.appId, action: meta && meta.action, state: "PENDING", message: "正在核对工作流结果"});
        setTimeout(function () {
            queryStatus(id, function (res) {
                if (res.ok && res.state === "DONE") {
                    busy = false;
                    $.modal.closeLoading();
                    done({code: 0, data: res.row.app_id, msg: "对账完成，操作已生效"});
                } else if (res.ok && res.state !== "MANUAL" && remaining > 1) {
                    follow(id, done, remaining - 1, meta);
                } else {
                    var message = res.ok
                        ? (res.state === "MANUAL" ? "操作需人工核对" : "操作仍在对账")
                        : (res.msg || "暂时无法查询进度");
                    remember({
                        requestId: id,
                        appId: meta && meta.appId,
                        action: meta && meta.action,
                        state: res.ok && res.state === "MANUAL" ? "MANUAL" : "PENDING",
                        message: message
                    });
                    busy = false;
                    $.modal.closeLoading();
                    $.modal.alertWarning(message + "，请保留原操作号 " + id);
                }
            });
        }, 1500);
    }

    function summarizeBatch(items) {
        var counts = {DONE: 0, PENDING: 0, MANUAL: 0, REJECTED: 0, UNKNOWN: 0};
        items.forEach(function (it) {
            if (counts.hasOwnProperty(it.state)) counts[it.state]++;
            else counts.UNKNOWN++;
        });
        var parts = [
            "成功 " + counts.DONE + " 项",
            "待查 " + counts.PENDING + " 项",
            "人工 " + counts.MANUAL + " 项",
            "拒绝 " + counts.REJECTED + " 项"
        ];
        if (counts.UNKNOWN > 0) parts.push("待核对 " + counts.UNKNOWN + " 项");
        return parts.join(" · ");
    }

    function updateBatchRow(id, state, msg) {
        var row = $('#approval-batch-panel tr[data-request-id="' + id + '"]');
        if (!row.length) return;
        row.attr("data-state", state);
        row.find(".batch-item-state").html(badge(state));
        row.find(".batch-item-msg").text(msg || "");
        if (state === "DONE") {
            row.find(".batch-item-query").remove();
        }
        var currentItems = [];
        $("#approval-batch-panel tbody tr").each(function () {
            currentItems.push({state: $(this).attr("data-state")});
        });
        $("#approval-batch-summary").text(summarizeBatch(currentItems));
    }

    function queryBatchItem(id) {
        queryStatus(id, function (res) {
            if (res.ok) {
                var msg = res.state === "DONE" ? "对账完成，操作已生效"
                    : (res.state === "MANUAL" ? "需管理员人工核对" : "仍在对账中，请稍后刷新");
                updateBatchRow(id, res.state, msg);
                if (res.state === "DONE" && $.table && $("#bootstrap-table").length) {
                    $.table.refresh();
                }
            } else {
                updateBatchRow(id, "UNKNOWN", res.msg || "暂时无法查询进度");
            }
        });
    }

    function followBatchItem(item, remaining) {
        setTimeout(function () {
            queryStatus(item.requestId, function (res) {
                if (res.ok && res.state === "DONE") {
                    updateBatchRow(item.requestId, "DONE", "对账完成，操作已生效");
                    if ($.table && $("#bootstrap-table").length) $.table.refresh();
                } else if (res.ok && res.state === "MANUAL") {
                    updateBatchRow(item.requestId, "MANUAL", "需管理员人工核对");
                } else if (res.ok && remaining > 1) {
                    followBatchItem(item, remaining - 1);
                } else {
                    var msg = res.ok ? "操作仍在对账，可点击查原号进度" : (res.msg || "暂时无法查询进度，可点击查原号进度");
                    updateBatchRow(item.requestId, "PENDING", msg);
                }
            });
        }, 1500);
    }

    function renderBatchResult(items) {
        var rowsHtml = items.map(function (it) {
            var st = it.state || "UNKNOWN";
            var canQuery = st === "PENDING" || st === "MANUAL" || st === "UNKNOWN";
            var defaultMsg = st === "DONE" ? "已生效" : (it.message || "");
            if (canQuery) {
                remember({requestId: it.requestId, appId: it.appId, action: "batch", state: st, message: defaultMsg});
            }
            var actionCell = canQuery
                ? '<button type="button" class="btn btn-xs btn-info batch-item-query" data-query-request="' +
                  escapeHtml(it.requestId) + '" onclick="approval.queryBatchItem(\'' +
                  escapeHtml(it.requestId) + '\')">查原号进度</button>'
                : "-";
            return '<tr data-app-id="' + escapeHtml(it.appId) + '" data-request-id="' + escapeHtml(it.requestId) +
                '" data-state="' + escapeHtml(st) + '">' +
                "<td>#" + escapeHtml(it.appId) + "</td>" +
                '<td><code>' + escapeHtml(it.requestId) + "</code></td>" +
                '<td class="batch-item-state">' + badge(st) + "</td>" +
                '<td class="batch-item-msg">' + escapeHtml(defaultMsg) + "</td>" +
                "<td>" + actionCell + "</td>" +
                "</tr>";
        }).join("");

        var html = '<div id="approval-batch-panel" class="panel panel-warning" style="margin:10px 0;">' +
            '<div class="panel-heading"><strong>批量处理逐项结果（禁止整批自动重提，待查项仅按原号查询）</strong>' +
            ' — <span id="approval-batch-summary">' + escapeHtml(summarizeBatch(items)) + "</span></div>" +
            '<div class="panel-body" style="padding:8px;">' +
            '<table class="table table-bordered table-condensed" style="margin-bottom:0;"><thead><tr>' +
            "<th>申请</th><th>原操作号</th><th>状态</th><th>说明</th><th>操作</th>" +
            "</tr></thead><tbody>" + rowsHtml + "</tbody></table></div></div>";
        mountPanel("approval-batch-panel", html);

        items.forEach(function (it) {
            if (it.state === "PENDING" && it.requestId) {
                followBatchItem(it, 16);
            }
        });
    }

    function submit(path, data, done, json) {
        if (busy) return;
        busy = true;
        var waiting = false;
        $.ajax({
            url: base + path, type: "POST", dataType: "json",
            data: json ? JSON.stringify(data) : data,
            contentType: json ? "application/json" : (data instanceof FormData ? false : "application/x-www-form-urlencoded"),
            processData: !(data instanceof FormData)
        }).done(function (result) {
            if (result && Array.isArray(result.items)) {
                var allDone = result.code === 0 && result.items.every(function (it) { return it.state === "DONE"; });
                if (allDone) {
                    $("#approval-batch-panel").remove();
                    if (done) done(result);
                } else {
                    renderBatchResult(result.items);
                    if (result.items.some(function (it) { return it.state === "DONE"; }) && $.table && $("#bootstrap-table").length) {
                        $.table.refresh();
                    }
                    if ($.modal && $.modal.msgWarning) $.modal.msgWarning("批量请求包含待确认或失败项，请查看逐项状态");
                }
                return;
            }
            if (result && result.code === 0) done(result);
            else if (result && result.state === "PENDING" && result.requestId) {
                waiting = true;
                $.modal.loading("请求已受理，正在核对工作流结果…");
                follow(result.requestId, done, 16, {action: path, appId: data && data.appId});
            } else if (result && result.state === "MANUAL") {
                if (result.requestId) {
                    remember({requestId: result.requestId, action: path, state: "MANUAL", message: result.msg || "需人工核对"});
                }
                $.modal.alertWarning(result.msg);
            } else {
                $.modal.alertError((result && result.msg) || "操作失败，请刷新后重试");
            }
        }).fail(function () {
            var reqId = (!json && data && !(data instanceof FormData) && data.requestId) ? data.requestId : null;
            if (reqId) {
                remember({requestId: reqId, action: path, state: "UNKNOWN", message: "请求未收到响应，请先查原号状态"});
            }
            $.modal.alertError("未收到结果，请刷新确认或查原号状态");
        }).always(function () { if (!waiting) busy = false; });
    }

    function change(id, action) {
        var row = $("#bootstrap-table").bootstrapTable("getData").find(function (r) { return r.id == id; });
        if (!row) return $.table.refresh();
        var label = {claim: "领取并办理", release: "释放", remove: "关闭"}[action];
        $.modal.confirm("确认" + label + "这张申请？", function () {
            submit(action === "remove" ? action : action + "/" + id, snapshot(row, action), function () {
                $.table.refresh();
                if (action === "claim") $.operate.process2(id);
            });
        });
    }

    function batch(action) {
        var rows = $("#bootstrap-table").bootstrapTable("getSelections");
        if (!rows.length) return $.modal.alertWarning("请选择申请");
        var data = rows.map(function (row) { return snapshot(row, action); });
        $.modal.confirm("确认" + (action === "claimAll" ? "领取" : "通过") + rows.length + " 张申请？", function () {
            submit(action, data, function () {
                $.modal.msgSuccess("操作成功");
                $.table.refresh();
            }, true);
        });
    }

    function application(path, fields) {
        var data = new FormData(document.getElementById("form-bdapForm-submit"));
        fields.requestId = operation(path);
        Object.keys(fields).forEach(function (key) { data.append(key, fields[key]); });
        submit(path, data, $.operate.successTabCallback);
    }

    $(function () { renderTrackedPanel(); });

    return {
        operation: operation,
        submit: submit,
        change: change,
        batch: batch,
        application: application,
        queryStatus: queryStatus,
        queryBatchItem: queryBatchItem,
        checkTracked: checkTracked,
        tracked: loadTracked,
        renderBatchResult: renderBatchResult
    };
})();
