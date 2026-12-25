var commentRenderer = function(){
  const commentType = {
    check: "check",
    submit: "make",
    resubmit: "resubmit",
    reassign: "reassign",
    operate: "operate"
  }
  const actionType = {
    submit: "0",
    reject: "1",
    approve: "2",
    resubmit: "3",
    reassign: "4",
    finish:"5",
    return:"6"
  }

  this.renderComment = function(data){
    for(let comment of data){
      var commentContainer = $("<div class='comment-container'></div>");
      $("#comment-list").append(commentContainer);
      var timelineHTML = '<div class="timeline"><div class="role-label">'
      + comment.assignGroup + ':' + comment.assignee 
      +'</div><div class="icon"><i class="fa fa-user user-icon"></i><i class="fa fa-circle circle-icon"></i></div><div class="time-label">'
      + comment.createdTime
      +'</div><div class="vline"></div><hr class="hline" /></div>'
      commentContainer.html(timelineHTML);


      var commentBox = $('<div class="comment-box"></div>');
      commentContainer.append(commentBox);

      if(comment.actionEvent == commentType.submit || comment.actionEvent == commentType.resubmit){
        commentContainer.find(".role-label").addClass("maker");
        commentBox.append($('<div class="comment-type-submit">提交申请</div>'));
        var submitContent = $('<div class="comment-content"><div class="comment-li">提交人：<span class="">'
          + comment.createdBy
          + '</span></div><div class="comment-li">提交类型：<span class="comment-value"> action </span></div></div>');
        commentBox.append(submitContent);
  
          if(comment.actionType == actionType.submit){
            commentBox.find(".comment-value").text("新建申请").css("background-color", "#23C6C8");
          }else if (comment.actionType == actionType.resubmit){
            commentBox.find(".comment-value").text("修改申请").css("background-color", "#F8AC59");
            if (comment.actionEvent == commentType.resubmit && comment.remarks) {
              var remarkRow = $('<div class="comment-li remarks">系统说明：<span class="comment-remark"></span></div>');
              remarkRow.find(".comment-remark").text(comment.remarks);
              submitContent.append(remarkRow);
            }
          }
      }else if(comment.actionEvent == commentType.reassign){
        commentContainer.find(".role-label").addClass("checker");
        commentBox.append($('<div class="comment-type-reassign">重新分配</div>'));
        commentBox.append($('<div class="comment-content"><div class="comment-li">分配人：<span class="">' 
        + comment.createdBy 
        + '</span></div><div class="comment-li">被分配：<span class="comment-remark">'
        + comment.remarks
        + '</span></div></div>'));
      }else if(comment.actionEvent == commentType.operate){
          if(comment.remarks == null) {comment.remarks = "无"; }
          commentContainer.find(".role-label").addClass("operator");
          commentBox.append($('<div class="comment-type-operate">执行</div>'));
          commentBox.append($('<div class="comment-content"><div class="comment-li assignee">处理人：<span class="">'
              + comment.createdBy
              + '</span></div><div class="comment-li outcome">执行状态：<span class="comment-value"> action </span></div>'
              + '<div class="comment-li remarks">备注/意见：<span class="comment-remark">'
              + comment.remarks
              + '</span></div></div>'));

        if(comment.actionType == actionType.return) {
          commentBox.find(".comment-value").text("退回修改").css("background-color", "#1C84C6");
        }
      }else{
        if(comment.remarks == null) {comment.remarks = "无"; }
        commentContainer.find(".role-label").addClass("checker");
        commentBox.append($('<div class="comment-type-check">审核</div>'));
        commentBox.append($('<div class="comment-content"><div class="comment-li assignee">审核人：<span class="">' 
        + comment.createdBy 
        + '</span></div><div class="comment-li outcome">审核结果：<span class="comment-value"> action </span></div>'
        + '<div class="comment-li remarks">备注/意见：<span class="comment-remark">'
        + comment.remarks
        + '</span></div></div>'));

        if(comment.actionType == actionType.reject){
          commentBox.find(".comment-value").text("退回").css("background-color", "#ED5565");
        }else if (comment.actionType == actionType.approve){
          commentBox.find(".comment-value").text("通过").css("background-color", "#1AB394");
        }else if (comment.actionType == actionType.finish){
          commentBox.find(".comment-li.outcome").html('执行状态：<span class="comment-value"> action </span>');
          commentBox.find(".comment-value").text("完成").css("background-color", "#1C84C6");
          commentBox.find(".comment-li.assignee").html('处理人：<span class="">' + comment.createdBy + '</span>');
          commentBox.find(".comment-type-check").text("申请完成");
        }
      }
    }
    var currentNode = '<div class="comment-container" id="endNode"><div class="timeline"><div class="role-label pending" id="assigneeLabel"> assignee </div>'
    + '<div class="icon"><i class="fa fa-user user-icon pending"></i></div></div></div>';
    $("#comment-list").append(currentNode);
  }
  return {
    renderComment: this.renderComment
  };
}();
