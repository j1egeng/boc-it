(function ($) {
    'use strict';
    var menu = $('#approval-inbox');
    if (!menu.length) return;
    var root = ctx + 'bdap/bdapApp/', api = root + 'inbox';
    var page = 1, sequence = 0;
    var titles = {REVIEW: '待审批', EXECUTION: '待执行', REJECTED: '驳回待修改',
        RETURNED: '退回待补充', COMPLETE: '申请已办结'};
    var items = $('#approval-items');

    function expired() {
        items.empty().append($('<p>').text('通知暂时不可用，请刷新页面'));
        $('#approval-summary, #approval-count').empty();
    }

    function open(item) {
        $.post(api + '/' + item.id + '/read', {}).done(function (result) {
            if (result.code === 0) {
                menu.removeClass('open');
                $('#approval-bell').attr('aria-expanded', 'false');
                $.modal.openFullDisplay('申请详情', root + 'detail/' + item.app_id);
            } else {
                $.modal.msgWarning('通知已失效，请查看最新待办');
            }
            load(1);
        }).fail(expired);
    }

    function load(target) {
        var ticket = ++sequence;
        $.getJSON(api, {page: target}).done(function (result) {
            if (ticket !== sequence) return;
            if (result.code !== 0) return expired();
            var data = result.data;
            if (target > 1 && !data.items.length) return load(target - 1);
            page = target;
            $('#approval-count').text(data.unread || '').toggle(data.unread > 0);
            $('#approval-summary').text(data.unread + ' 条未读');
            $('#approval-page').text('第 ' + page + ' 页');
            $('#approval-prev').prop('disabled', page === 1);
            $('#approval-next').prop('disabled', !data.hasMore);
            items.empty();
            if (!data.items.length) items.append($('<p>').text('暂无审批通知'));
            data.items.forEach(function (item) {
                var button = $('<button type="button">').toggleClass('fresh', !!Number(item.unread));
                if (Number(item.overdue)) button.append($('<b>').text('超时催办'));
                button.append($('<strong>').text(titles[item.kind] + ' · ' + item.ref_no));
                button.append($('<small>').text(item.due ? '办理期限 ' + item.due : '办结时间 ' + item.issued));
                items.append(button.on('click', function () { open(item); }));
            });
        }).fail(function () { if (ticket === sequence) expired(); });
    }

    $('#approval-panel').on('click', function (e) { e.stopPropagation(); });
    $('#approval-prev').on('click', function () { load(page - 1); });
    $('#approval-next').on('click', function () { load(page + 1); });
    menu.on('show.bs.dropdown', function () { load(1); });
    setInterval(function () { if (!document.hidden && !menu.hasClass('open')) load(1); }, 60000);
    load(1);
})(jQuery);
