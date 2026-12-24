// A request ID belongs to a specific rendered version, including retries.
var approval = (function () {
    var keys = {};
    var busy = false;
    var base = ctx + "bdap/bdapApp/";
    var legacyStorageKey = "bocit.approval.tracked.v1";
    var memoryTracked = null;
    var storageError = "";
    var maxPollConcurrency = 4;
    var defaultMaxPolls = 16;
    var pollIntervalMs = 1500;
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

    function actorScope() {
        var id = typeof window.BOCIT_ACTOR_ID !== "undefined" ? window.BOCIT_ACTOR_ID : null;
        if (id === null || id === undefined || id === "") return "anon";
        return "u" + String(id).replace(/[^0-9A-Za-z_-]/g, "");
    }

    function currentStorageKey() {
        return "bocit.approval.tracked.v2." + actorScope();
    }

    function cleanupLegacyStorage() {
        try {
            if (window.sessionStorage && window.sessionStorage.getItem(legacyStorageKey) !== null) {
                window.sessionStorage.removeItem(legacyStorageKey);
            }
        } catch (e) {}
    }

    function sanitizeMessage(msg) {
        var text = String(msg == null ? "" : msg).replace(/[\r\n]+/g, " ").trim();
        return text.length > 120 ? text.slice(0, 120) : text;
    }

    function normalizeAppId(appId) {
        if (appId === null || appId === undefined || appId === "") return null;
        var n = Number(appId);
        return isFinite(n) && n > 0 ? Math.floor(n) : null;
    }

    function normalizeState(state) {
        if (state === "DONE" || state === "PENDING" || state === "MANUAL" || state === "REJECTED" || state === "UNKNOWN") {
            return state;
        }
        return "UNKNOWN";
    }

    function operation(key) {
        if (!keys[key]) keys[key] = window.crypto.randomUUID();
        return keys[key];
    }

    function snapshot(row, action) {
        return {
            appId: row.id,
            taskId: row.taskId,
            version: row.version,
            requestId: operation([action, row.id, row.version, row.taskId].join("/"))
        };
    }

    function cloneTracked(list) {
        return list.map(function (it) {
            return {
                requestId: it.requestId,
                appId: it.appId,
                state: it.state,
                message: it.message,
                updatedAt: it.updatedAt
            };
        });
    }

    function readStorageRaw() {
        if (!window.sessionStorage) return null;
        return window.sessionStorage.getItem(currentStorageKey());
    }

    function loadTracked() {
        cleanupLegacyStorage();
        var key = currentStorageKey();
        try {
            var raw = readStorageRaw();
            if (raw === null) {
                if (storageError && memoryTracked && memoryTracked.key === key) {
                    return cloneTracked(memoryTracked.items);
                }
                memoryTracked = {key: key, items: []};
                return [];
            }
            var parsed = JSON.parse(raw);
            if (!Array.isArray(parsed)) return [];
            var normalized = [];
            var seen = {};
            for (var i = 0; i < parsed.length; i++) {
                var item = parsed[i];
                if (!item || !item.requestId || seen[item.requestId]) continue;
                var st = normalizeState(item.state);
                if (st === "DONE" || st === "REJECTED") continue;
                seen[item.requestId] = true;
                normalized.push({
                    requestId: String(item.requestId),
                    appId: normalizeAppId(item.appId),
                    state: st,
                    message: sanitizeMessage(item.message),
                    updatedAt: item.updatedAt || ""
                });
            }
            if (storageError && memoryTracked && memoryTracked.key === key) {
                // Keep any in-memory entries that failed to persist to sessionStorage.
                for (var j = 0; j < memoryTracked.items.length; j++) {
                    var mem = memoryTracked.items[j];
                    if (mem && mem.requestId && !seen[mem.requestId]) {
                        seen[mem.requestId] = true;
                        normalized.push(mem);
                    }
                }
            }
            memoryTracked = {key: key, items: cloneTracked(normalized)};
            return normalized;
        } catch (e) {
            if (memoryTracked && memoryTracked.key === key) {
                return cloneTracked(memoryTracked.items);
            }
            return [];
        }
    }

    function saveTracked(list) {
        var key = currentStorageKey();
        var filtered = [];
        var seen = {};
        for (var i = 0; i < list.length; i++) {
            var item = list[i];
            if (!item || !item.requestId || seen[item.requestId]) continue;
            var st = normalizeState(item.state);
            if (st === "DONE" || st === "REJECTED") continue;
            seen[item.requestId] = true;
            filtered.push({
                requestId: String(item.requestId),
                appId: normalizeAppId(item.appId),
                state: st,
                message: sanitizeMessage(item.message),
                updatedAt: item.updatedAt || new Date().toISOString()
            });
        }
        // Always keep full unfinished list in memory with zero silent truncation.
        memoryTracked = {key: key, items: cloneTracked(filtered)};
        try {
            if (!window.sessionStorage) {
                throw new Error("浏览器未启用 sessionStorage");
            }
            if (filtered.length === 0) {
                window.sessionStorage.removeItem(key);
            } else {
                window.sessionStorage.setItem(key, JSON.stringify(filtered));
            }
            storageError = "";
            return true;
        } catch (e) {
            storageError = "浏览器本地存储写入失败（" + sanitizeMessage(e && (e.name || e.message) || "存储受限") +
                "），当前页面已保留全部 " + filtered.length + " 条未完成操作号，请先复制留存，切勿直接刷新或重复提交。";
            if ($.modal && $.modal.msgWarning) {
                $.modal.msgWarning("浏览器存储受限，请复制保存未完成操作号");
            }
            return false;
        }
    }

    function rememberMany(entries) {
        if (!Array.isArray(entries) || !entries.length) return;
        var existing = loadTracked();
        var byId = {};
        var order = [];
        for (var i = 0; i < existing.length; i++) {
            byId[existing[i].requestId] = existing[i];
            order.push(existing[i].requestId);
        }
        var now = new Date().toISOString();
        for (var j = 0; j < entries.length; j++) {
            var entry = entries[j];
            if (!entry || !entry.requestId) continue;
            var reqId = String(entry.requestId);
            var st = normalizeState(entry.state);
            if (st === "DONE" || st === "REJECTED") {
                if (byId[reqId]) delete byId[reqId];
                continue;
            }
            var prev = byId[reqId];
            var merged = {
                requestId: reqId,
                appId: normalizeAppId(entry.appId) || (prev ? prev.appId : null),
                state: st,
                message: sanitizeMessage(entry.message || (prev ? prev.message : "")),
                updatedAt: now
            };
            byId[reqId] = merged;
            if (!prev) {
                order.unshift(reqId);
            }
        }
        var next = [];
        var emitted = {};
        for (var k = 0; k < order.length; k++) {
            var id = order[k];
            if (byId[id] && !emitted[id]) {
                emitted[id] = true;
                next.push(byId[id]);
            }
        }
        saveTracked(next);
        renderTrackedPanel();
    }

    function remember(entry) {
        if (!entry || !entry.requestId) return;
        rememberMany([entry]);
    }

    function forgetMany(requestIds) {
        if (!Array.isArray(requestIds) || !requestIds.length) return;
        rememberMany(requestIds.map(function (id) { return {requestId: id, state: "DONE"}; }));
    }

    function exportTrackedText(list) {
        return list.map(function (it) {
            return (it.appId ? ("#" + it.appId) : "#-") + "\t" + it.requestId + "\t" + it.state;
        }).join("\n");
    }

    function copyTrackedIds() {
        var list = loadTracked();
        var text = exportTrackedText(list);
        if (!text) return;
        var box = document.getElementById("approval-export-ids");
        if (box) {
            box.value = text;
            box.style.display = "block";
            box.focus();
            box.select();
        }
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(text).then(function () {
                if ($.modal && $.modal.msgSuccess) $.modal.msgSuccess("已复制 " + list.length + " 条未完成操作号");
            }).catch(function () {
                try { document.execCommand("copy"); } catch (e) {}
            });
        } else {
            try { document.execCommand("copy"); } catch (e) {}
        }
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
                var msg = (result && result.msg) ? result.msg : "未找到操作状态，结果未知，请勿重复提交";
                remember({requestId: id, state: "UNKNOWN", message: msg});
                if (onResult) onResult({ok: false, state: "UNKNOWN", msg: msg});
            }
        }).fail(function () {
            var msg = "查询进度中断，结果未知，请稍后按原号查询，切勿重复提交";
            remember({requestId: id, state: "UNKNOWN", message: msg});
            if (onResult) onResult({ok: false, state: "UNKNOWN", msg: msg});
        });
    }

    function renderTrackedPanel() {
        var list = loadTracked();
        if (!list.length && !storageError) {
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

        var storageWarnHtml = storageError
            ? '<div id="approval-storage-warning" class="alert alert-danger" style="margin:6px 0;padding:6px 10px;">' +
              '<strong>存储降级提示：</strong>' + escapeHtml(storageError) +
              ' <button type="button" class="btn btn-xs btn-default" onclick="approval.copyTrackedIds()">复制全部未完成操作号</button>' +
              '<textarea id="approval-export-ids" readonly="readonly" rows="4" class="form-control" style="margin-top:6px;font-family:monospace;font-size:12px;">' +
              escapeHtml(exportTrackedText(list)) + "</textarea></div>"
            : '<textarea id="approval-export-ids" readonly="readonly" rows="3" class="form-control" style="display:none;margin-top:6px;font-family:monospace;font-size:12px;">' +
              escapeHtml(exportTrackedText(list)) + "</textarea>";

        var tableWrapStyle = list.length > 10 ? "max-height:280px;overflow-y:auto;margin-top:6px;" : "margin-top:6px;";
        var html = '<div id="approval-tracked-panel" class="alert alert-warning" style="margin:10px 0;background:#fffbe6;border-color:#ffe58f;color:#333;">' +
            '<div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:6px;">' +
            '<strong>待核对操作号（共 ' + list.length + ' 条，仅查原号，不重复提交）</strong>' +
            '<button type="button" class="btn btn-xs btn-default" onclick="approval.copyTrackedIds()">导出/复制操作号</button>' +
            "</div>" +
            storageWarnHtml +
            '<div style="' + tableWrapStyle + '">' +
            '<table class="table table-condensed" style="margin:0;"><thead><tr>' +
            "<th>申请</th><th>原操作号</th><th>状态</th><th>说明</th><th>操作</th>" +
            "</tr></thead><tbody>" + rowsHtml + "</tbody></table></div></div>";
        mountPanel("approval-tracked-panel", html);
    }

    function checkTracked(id) {
        queryStatus(id, function (res) {
            if (res.ok && res.state === "DONE") {
                if ($.modal && $.modal.msgSuccess) $.modal.msgSuccess("操作号 " + id + " 已生效");
                if ($.table && $("#bootstrap-table").length) $.table.refresh();
            } else if (!res.ok) {
                var tr = $('tr[data-tracked-request="' + id + '"]');
                if (tr.length) {
                    tr.attr("data-state", "UNKNOWN");
                    tr.find(".tracked-state").html(badge("UNKNOWN"));
                    tr.find(".tracked-msg").text(res.msg);
                }
            }
        });
    }

    function follow(id, done, remaining, meta) {
        // Only poll the accepted command. Never replay a form with a new request ID.
        remember({requestId: id, appId: meta && meta.appId, state: "PENDING", message: "正在核对工作流结果"});
        setTimeout(function () {
            queryStatus(id, function (res) {
                if (res.ok && res.state === "DONE") {
                    busy = false;
                    $.modal.closeLoading();
                    done({code: 0, data: res.row.app_id, msg: "对账完成，操作已生效"});
                } else if (res.ok && res.state !== "MANUAL" && remaining > 1) {
                    follow(id, done, remaining - 1, meta);
                } else {
                    var nextState = !res.ok ? "UNKNOWN" : (res.state === "MANUAL" ? "MANUAL" : "PENDING");
                    var message = !res.ok
                        ? (res.msg || "暂时无法查询进度，结果未知")
                        : (res.state === "MANUAL" ? "操作需人工核对" : "操作仍在对账（已达自动轮询上限）");
                    remember({
                        requestId: id,
                        appId: meta && meta.appId,
                        state: nextState,
                        message: message
                    });
                    busy = false;
                    $.modal.closeLoading();
                    $.modal.alertWarning(message + "，请保留原操作号 " + id);
                }
            });
        }, pollIntervalMs);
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
                updateBatchRow(id, "UNKNOWN", res.msg || "暂时无法查询进度，结果未知");
            }
        });
    }

    function startBatchPolling(pendingItems, maxPolls) {
        if (!pendingItems.length) return;
        var queue = pendingItems.map(function (it) {
            return {requestId: it.requestId, appId: it.appId, remaining: maxPolls};
        });
        var inFlight = 0;

        function pump() {
            while (inFlight < maxPollConcurrency && queue.length > 0) {
                (function (task) {
                    inFlight++;
                    queryStatus(task.requestId, function (res) {
                        inFlight--;
                        if (res.ok && res.state === "DONE") {
                            updateBatchRow(task.requestId, "DONE", "对账完成，操作已生效");
                            if ($.table && $("#bootstrap-table").length) $.table.refresh();
                        } else if (res.ok && res.state === "MANUAL") {
                            updateBatchRow(task.requestId, "MANUAL", "需管理员人工核对");
                        } else if (!res.ok) {
                            updateBatchRow(task.requestId, "UNKNOWN", res.msg || "查询进度中断，结果未知，请手动点击查原号进度");
                        } else if (task.remaining > 1) {
                            task.remaining--;
                            setTimeout(function () {
                                queue.push(task);
                                pump();
                            }, pollIntervalMs);
                        } else {
                            var limitMsg = "仍在对账（已达自动轮询上限），请手动点击查原号进度";
                            remember({requestId: task.requestId, appId: task.appId, state: "PENDING", message: limitMsg});
                            updateBatchRow(task.requestId, "PENDING", limitMsg);
                        }
                        pump();
                    });
                })(queue.shift());
            }
        }

        setTimeout(pump, pollIntervalMs);
    }

    function renderBatchResult(items, options) {
        var opts = options || {};
        var toTrack = [];
        var rowsHtml = items.map(function (it) {
            var st = normalizeState(it.state);
            var canQuery = st === "PENDING" || st === "MANUAL" || st === "UNKNOWN";
            var defaultMsg = st === "DONE" ? "已生效" : (it.message || "");
            if (it.requestId) {
                toTrack.push({requestId: it.requestId, appId: it.appId, state: st, message: defaultMsg});
            }
            var actionCell = canQuery
                ? '<button type="button" class="btn btn-xs btn-info batch-item-query" data-query-request="' +
                  escapeHtml(it.requestId) + '" onclick="approval.queryBatchItem(\'' +
                  escapeHtml(it.requestId) + '\')">查原号进度</button>'
                : "-";
            return '<tr data-app-id="' + escapeHtml(it.appId) + '" data-request-id="' + escapeHtml(it.requestId) +
                '" data-state="' + escapeHtml(st) + '">' +
                "<td>" + (it.appId ? ("#" + escapeHtml(it.appId)) : "-") + "</td>" +
                '<td><code>' + escapeHtml(it.requestId) + "</code></td>" +
                '<td class="batch-item-state">' + badge(st) + "</td>" +
                '<td class="batch-item-msg">' + escapeHtml(defaultMsg) + "</td>" +
                "<td>" + actionCell + "</td>" +
                "</tr>";
        }).join("");

        // Single atomic update to storage & tracked panel (no truncation, DONE/REJECTED cleaned).
        if (toTrack.length) {
            rememberMany(toTrack);
        }

        var html = '<div id="approval-batch-panel" class="panel panel-warning" style="margin:10px 0;">' +
            '<div class="panel-heading"><strong>批量处理逐项结果（禁止整批自动重提，待查项仅按原号查询）</strong>' +
            ' — <span id="approval-batch-summary">' + escapeHtml(summarizeBatch(items)) + "</span></div>" +
            '<div class="panel-body" style="padding:8px;">' +
            '<table class="table table-bordered table-condensed" style="margin-bottom:0;"><thead><tr>' +
            "<th>申请</th><th>原操作号</th><th>状态</th><th>说明</th><th>操作</th>" +
            "</tr></thead><tbody>" + rowsHtml + "</tbody></table></div></div>";
        mountPanel("approval-batch-panel", html);

        if (opts.autoPoll !== false) {
            var pendingItems = items.filter(function (it) { return it.state === "PENDING" && it.requestId; });
            startBatchPolling(pendingItems, opts.maxPolls || defaultMaxPolls);
        }
    }

    function extractAppIdFromPath(path) {
        if (!path) return null;
        var m = String(path).match(/(?:claim|release|reassign|submit-check-form)\/(\d+)/);
        return m ? normalizeAppId(m[1]) : null;
    }

    // Extract ONLY non-sensitive {requestId, appId} from all 4 request payload shapes:
    // JSON array (batch), FormData (new/edit app), URL-encoded string (review form), or plain object.
    function extractPendingRefs(path, data, json) {
        var pathAppId = extractAppIdFromPath(path);
        var refs = [];
        if (json && Array.isArray(data)) {
            for (var i = 0; i < data.length; i++) {
                if (data[i] && data[i].requestId) {
                    refs.push({requestId: String(data[i].requestId), appId: normalizeAppId(data[i].appId)});
                }
            }
            return refs;
        }
        if (typeof FormData !== "undefined" && data instanceof FormData) {
            var fdReq = typeof data.get === "function" ? data.get("requestId") : null;
            if (fdReq) {
                var fdApp = typeof data.get === "function" ? (data.get("appId") || data.get("id")) : null;
                refs.push({requestId: String(fdReq), appId: normalizeAppId(fdApp) || pathAppId});
            }
            return refs;
        }
        if (typeof data === "string") {
            var reqMatch = data.match(/(?:^|&)requestId=([^&]+)/);
            if (reqMatch) {
                var strReq = decodeURIComponent(reqMatch[1].replace(/\+/g, " "));
                var appMatch = data.match(/(?:^|&)(?:appId|id)=(\d+)/);
                var strApp = appMatch ? normalizeAppId(appMatch[1]) : pathAppId;
                refs.push({requestId: strReq, appId: strApp});
            }
            return refs;
        }
        if (data && typeof data === "object" && data.requestId) {
            refs.push({requestId: String(data.requestId), appId: normalizeAppId(data.appId || data.id) || pathAppId});
        }
        return refs;
    }

    function submit(path, data, done, json) {
        if (busy) return;
        busy = true;
        var waiting = false;
        var refs = extractPendingRefs(path, data, json);
        var firstRef = refs.length ? refs[0] : null;
        $.ajax({
            url: base + path, type: "POST", dataType: "json",
            data: json ? JSON.stringify(data) : data,
            contentType: json ? "application/json" : (data instanceof FormData ? false : "application/x-www-form-urlencoded"),
            processData: !(data instanceof FormData)
        }).done(function (result) {
            if (result && Array.isArray(result.items)) {
                var allDone = result.code === 0 && result.items.every(function (it) { return it.state === "DONE"; });
                if (allDone) {
                    forgetMany(result.items.map(function (it) { return it.requestId; }).filter(Boolean));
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
            if (result && result.code === 0) {
                if (refs.length) forgetMany(refs.map(function (r) { return r.requestId; }));
                if (done) done(result);
            } else if (result && result.state === "PENDING" && result.requestId) {
                waiting = true;
                $.modal.loading("请求已受理，正在核对工作流结果…");
                follow(result.requestId, done, defaultMaxPolls, {appId: firstRef && firstRef.appId});
            } else if (result && result.state === "MANUAL") {
                if (result.requestId) {
                    remember({
                        requestId: result.requestId,
                        appId: firstRef && firstRef.appId,
                        state: "MANUAL",
                        message: result.msg || "需人工核对"
                    });
                }
                $.modal.alertWarning(result.msg);
            } else {
                $.modal.alertError((result && result.msg) || "操作失败，请刷新后重试");
            }
        }).fail(function () {
            if (refs.length) {
                var unknownMsg = "请求响应中断，结果未知，请先查原号进度，切勿重复提交";
                var unknownEntries = refs.map(function (r) {
                    return {requestId: r.requestId, appId: r.appId, state: "UNKNOWN", message: unknownMsg};
                });
                if (json && Array.isArray(data)) {
                    renderBatchResult(unknownEntries, {autoPoll: false});
                } else {
                    rememberMany(unknownEntries);
                }
            }
            $.modal.alertError("未收到响应，结果未知，请按原操作号查询进度，切勿重复提交");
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
        renderBatchResult: renderBatchResult,
        copyTrackedIds: copyTrackedIds
    };
})();
