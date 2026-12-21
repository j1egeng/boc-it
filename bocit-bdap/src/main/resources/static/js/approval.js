// A request ID belongs to a specific rendered version, including retries.
var approval = (function () {
    var keys = {};
    var busy = false;
    var base = ctx + "bdap/bdapApp/";

    function operation(key) {
        if (!keys[key]) keys[key] = window.crypto.randomUUID();
        return keys[key];
    }

    function snapshot(row, action) {
        return {appId: row.id, taskId: row.taskId, version: row.version,
            requestId: operation([action, row.id, row.version, row.taskId].join("/"))};
    }

    function follow(id, done, remaining) {
        // Only poll the accepted command. Never replay a form with a new request ID.
        setTimeout(function () {
            $.getJSON(base + "recovery/" + id).done(function (result) {
                var row = result.data;
                if (row && row.state === "DONE") {
                    busy = false;
                    $.modal.closeLoading();
                    done({code: 0, data: row.app_id, msg: "对账完成，操作已生效"});
                } else if (row && row.state !== "MANUAL" && remaining > 1) {
                    follow(id, done, remaining - 1);
                } else {
                    stopWaiting(row && row.state === "MANUAL" ? "操作需人工核对" : "操作仍在对账");
                }
            }).fail(function () { stopWaiting("暂时无法查询进度"); });
        }, 1500);

        function stopWaiting(message) {
            busy = false;
            $.modal.closeLoading();
            $.modal.alertWarning(message + "，请保留原操作号 " + id);
        }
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
            if (result.code === 0) done(result);
            else if (result.state === "PENDING" && result.requestId) {
                waiting = true;
                $.modal.loading("请求已受理，正在核对工作流结果…");
                follow(result.requestId, done, 16);
            } else if (result.state === "MANUAL") $.modal.alertWarning(result.msg);
            else $.modal.alertError(result.msg || "操作失败，请刷新后重试");
        }).fail(function () {
            $.modal.alertError("未收到结果，请刷新确认或使用原操作重试");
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
    return {operation: operation, submit: submit, change: change, batch: batch, application: application};
})();
