var formRenderer = function () {
  var qnType = {
    text: "text",
    email: "email",
    number: "number",
    tel: "tel",
    textarea: "textarea",
    content: "content",
    dropdown: "dropdown",
    radio: "radio",
    checkbox: "checkbox",
    date: "date",
    dateRange: "dateRange",
    datetime: "datetime",
    datetimeRange: "datetimeRange",
    upload: "upload",
  };
  
  this.renderForm = function (form) {
    $("#form-title").html("<h3>" + form.name + "</h3>");
    var sectionList = form.bdapformSec;
    //sort sections according to sequence
    sectionList.sort((a, b) => a.sequence - b.sequence);
    // console.log(sectionList);
    if (sectionList.length > 0) {
      for (let sec of sectionList) {
        // add sections
        let section = $("<div class='card'></div>")
          .addClass("section-title")
          .attr("id", "section" + sec.id);
        $("#form-body").append(section);
        let sectionBody = $("<div class='card-body'></div>")
          .addClass("section-body")
          .attr("id", "sectionBody" + sec.id);
        $("#section" + sec.id).append(sectionBody);
        $("#sectionBody" + sec.id).append(
          $("<div class='card-title'></div>").text(sec.title)
        );
        $("#sectionBody" + sec.id).append(
          $("<div class='card-content row'></div>")
        );
        //get list of questions
        let qnList = form.bdapformQn.filter((q) => q.formSecId === sec.id);
        //sort qns according to sequence
        qnList.sort((a, b) => a.sequence - b.sequence);
        console.log(qnList);
        for (let qn of qnList) {
          //render question based on qnType
          renderQn(form, sec, qn);
        }
      }
    }

    //toggle section collapsing 
    $(".card-title").click(function () {
      $(this).next(".card-content").slideToggle();
    });
  }

  this.renderQn = function (form, section, qn) {
    let parentDiv = $("#sectionBody" + section.id + ">.card-content");
    let label = $("<label class='col-sm-3 control-label mt5'></label>");
    parentDiv.append(label);
    //isRequired
    if (qn.isRequired === "Y") {
      label.html("<span class='text-danger'>*</span>" + qn.title);
    } else {
      label.html(qn.title);
    }
    let formField = $("<div class='col-sm-8 mt5'></div>");
    parentDiv.append(formField);
    //switch qnTypes
    switch (qn.type) {
      case qnType.text:
        console.log("found text!");
        let inputText = $("<input type='text'></input>");
        inputText.addClass("form-control");
        inputText.attr("id", qn.id);
        inputText.attr("name", qn.id);
        //maxlength
        if (qn.length !== null) {
          inputText.attr("maxlength", qn.length);
        }
        formField.append(inputText);
        if (qn.isRequired === "Y"){
          inputText.rules("add", "required");
        }
        break;
      case qnType.email:
        console.log("found email!");
        let inputEmail = $("<input type='email'></input>");
        inputEmail.addClass("form-control");
        inputEmail.attr("id", qn.id);
        inputEmail.attr("name", qn.id);
        //maxlength
        if (qn.length !== null) {
          inputEmail.attr("maxlength", qn.length);
        }
        formField.append(inputEmail);
        if (qn.isRequired === "Y"){
          inputEmail.rules("add", "required");
        }
        break;
      case qnType.number:
        console.log("found number!");
        let inputNumber = $("<input type='number'></input>");
        inputNumber.addClass("form-control");
        inputNumber.attr("id", qn.id);
        inputNumber.attr("name", qn.id);
        //maxlength
        if (qn.length !== null) {
          inputNumber.attr("maxlength", qn.length);
        }
        formField.append(inputNumber);
        if (qn.isRequired === "Y"){
          inputNumber.rules("add", "required");
        }
        break;
      case qnType.tel:
        console.log("found tel!");
        let inputTel = $("<input type='tel'></input>");
        inputTel.addClass("form-control");
        inputTel.attr("id", qn.id);
        inputTel.attr("name", qn.id);
        //maxlength
        if (qn.length !== null) {
          inputTel.attr("maxlength", qn.length);
        }        
        formField.append(inputTel);
        if (qn.isRequired === "Y"){
          inputTel.rules("add", "required");
        }
        break;
      case qnType.textarea:
        console.log("found textarea!");
        let textarea = $("<textarea type='text'></textarea>");
        textarea.addClass("form-control");
        textarea.attr("id", qn.id);
        textarea.attr("name", qn.id);
        //maxlength
        if (qn.length !== null) {
          textarea.attr("maxlength", qn.length);
        }
        formField.append(textarea);
        if (qn.isRequired === "Y"){
          textarea.rules("add", "required");
        }
        break;
      case qnType.content:
        console.log("found content!");
        let content = $("<label></label>");
        content.addClass("control-label").text(qn.textContent);
        formField.append(content);
        break;
      case qnType.upload:
        console.log("found upload!");
        let upload = $("<input type='file'></input>");
        upload.addClass("form-control");
        // upload.attr("name", "file" + qn.id);
        upload.attr("name", qn.id);
        formField.append(upload);
        if (qn.isRequired === "Y"){
          upload.rules("add", "required");
        }
        break;
      case qnType.dropdown:
        console.log("found dropdown!");
        let dropdown = $("<select name='options'></select>");
        let defaultOption = $("<option value=''>------请选择------</option>");
        dropdown.append(defaultOption);
        let optionsData = getOptions(form, qn.id);
        for (let opt of optionsData) {
          console.log(opt);
          let newOption = $("<option></option>");
          newOption.attr("value", opt.dictLabel);
          newOption.text(opt.dictLabel);
          dropdown.append(newOption);
        }
        dropdown.addClass("form-control select2-hidden-accessible");
        dropdown.attr("name", qn.id);
        formField.append(dropdown);
        if (qn.isRequired === "Y"){
          dropdown.rules("add", "required");
        }
        break;
      case qnType.radio:
        console.log("found radio!");
        let radioData = getOptions(form, qn.id);
        for (let opt of radioData) {
          console.log(opt);
          let radiobox = $("<div class='radio-box' style='margin-top:-5px'></div>");
          let newOption = $("<input type='radio' class='iradio-blue'>");
          newOption.attr("value", opt.dictLabel);
          newOption.attr("name", qn.id);
          let newLabel = $("<label style='margin-top:4px'></label>");
          newLabel.text(opt.dictLabel);
          radiobox.append(newOption);
          radiobox.append(newLabel);
          formField.append(radiobox);
          if (qn.isRequired === "Y"){
            newOption.rules("add", "required");
          }

        }
        break;
      case qnType.checkbox:
        console.log("found checkbox!");
        let checkboxData = getOptions(form, qn.id);
        for (let opt of checkboxData) {
          console.log(opt);
          let checkobox = $("<div class='check-box' style='margin-top:-5px'></div>");
          let newOption = $("<input type='checkbox' class='iradio-blue'>");
          newOption.attr("value", opt.dictLabel);
          newOption.attr("name", qn.id);
          let newLabel = $("<label style='margin-top:4px'></label>");
          newLabel.text(opt.dictLabel);

          checkobox.append(newOption);
          checkobox.append(newLabel);
          formField.append(checkobox);
        }
        break;
      case qnType.datetime:
        console.log("found date!");
        let dateTimePicker = $("<div class='select-time'></div>");
        let dateTimeInput = $("<input type='text' class='form-control select-date-time' placeholder='select date'/>");
        dateTimeInput.attr("name", qn.id);
        dateTimeInput.attr("id", qn.title);
        if (qn.isRequired === "Y"){
          dateTimeInput.attr("required", true);
        }
        dateTimePicker.append(dateTimeInput);
        formField.append(dateTimePicker);
        renderDatetimePicker(qn.title);
        break;
      case qnType.datetimeRange:
        console.log("found dateRange!");
        //input field to be submitted
        var hiddenDateTimeRange = $("<input type='hidden'/>");
        //compiled date range to be submitted
        hiddenDateTimeRange.addClass("dateRange");
        hiddenDateTimeRange.attr("name", qn.id);

        let dateTimeRangePicker = $("<div class='select-time'></div>");
        dateTimeRangePicker.append(hiddenDateTimeRange);
        //start
        let startDateTimeInput = $("<input type='text' class='select-time form-control' placeholder='Start'/>");
        let startDateTimeTag = qn.title + "start";
        startDateTimeInput.attr("name", "pseudo");
        startDateTimeInput.attr("id", startDateTimeTag);
        startDateTimeInput.attr("style", "width:200px");
        startDateTimeInput.addClass("startDate");
        if (qn.isRequired === "Y"){
          startDateTimeInput.attr("required", true);
        }
        dateTimeRangePicker.append(startDateTimeInput);
        //-separator-
        dateTimeRangePicker.append($("<span>-</span>"));
        //end
        let endDateTimeInput = $("<input type='text' class='select-time form-control' placeholder='End'/>");
        let endTimeTag = qn.title + "end";
        endDateTimeInput.attr("name", "pseudo");
        endDateTimeInput.attr("id", endTimeTag);
        endDateTimeInput.attr("style", "width:200px");
        endDateTimeInput.addClass("endDate");
        if (qn.isRequired === "Y"){
          endDateTimeInput.attr("required", true);
        }
        dateTimeRangePicker.append(endDateTimeInput);
        formField.append(dateTimeRangePicker);
        renderDatetimeRangePicker(startDateTimeTag, endTimeTag);
        break;
        case qnType.date:
          console.log("found date!");
          let datePicker = $("<div class='select-time'></div>");
          let dateInput = $("<input type='text' class='form-control select-date-time' placeholder='select date'/>");
          dateInput.attr("name", qn.id);
          dateInput.attr("id", qn.title);
          if (qn.isRequired === "Y"){
            dateInput.attr("required", true);
          }
          datePicker.append(dateInput);
          formField.append(datePicker);
          renderDatePicker(qn.title);
          break;
        case qnType.dateRange:
          console.log("found dateRange!");
          //input field to be submitted
          var hiddenDateRange = $("<input type='hidden'/>");
          //compiled date range to be submitted
          hiddenDateRange.addClass("dateRange");
          hiddenDateRange.attr("name", qn.id);
        
          let dateRangePicker = $("<div class='select-time'></div>");
          dateRangePicker.append(hiddenDateRange);
          //start
          let startDateInput = $("<input type='text' class='select-time form-control' placeholder='Start'/>");
          let startTag = qn.title + "start";
          startDateInput.attr("name", "pseudo");
          startDateInput.attr("id", startTag);
          startDateInput.attr("style", "width:200px");
          startDateInput.addClass("startDate");
          if (qn.isRequired === "Y"){
            startDateInput.attr("required", true);
          }
          dateRangePicker.append(startDateInput);
          //-separator-
          dateRangePicker.append($("<span>-</span>"));
          //end
          let endDateInput = $("<input type='text' class='select-time form-control' placeholder='End'/>");
          let endTag = qn.title + "end";
          endDateInput.attr("name", "pseudo");
          endDateInput.attr("id", endTag);
          endDateInput.attr("style", "width:200px");
          endDateInput.addClass("endDate");
          if (qn.isRequired === "Y"){
            endDateInput.attr("required", true);
          }
          dateRangePicker.append(endDateInput);
          formField.append(dateRangePicker);
          renderDateRangePicker(startTag, endTag);
        
          break;

      /////////////default/////////////
      default:
        break;
    }
  }

  this.renderDatetimePicker = function (id) {
    layui.use('laydate', function () {
      var laydate = layui.laydate;
      var dateTimePicker = laydate.render({
        elem: '#' + id,
        max: 365,
        theme: 'molv',
        lang: 'en',
        format: 'yyyy-MM-dd HH:mm',
        type: 'datetime',
        btns: ['clear', 'now', 'confirm'],
        trigger: 'click'
      });
    });
  }

  this.renderDatetimeRangePicker =  function (startDateId, endDateId) {
    layui.use('laydate', function () {
      var laydate = layui.laydate;
      var startDateTime = laydate.render({
        elem: '#' + startDateId,
        theme: 'molv',
        lang: 'en',
        format: 'yyyy-MM-dd HH:mm',
        type: 'datetime',
        btns: ['clear', 'now', 'confirm'],
        trigger: 'click',
        done: function (value, date) {
          // 结束时间大于开始时间
          if (value !== '') {
            endDateTime.config.min.year = date.year;
            endDateTime.config.min.month = date.month - 1;
            endDateTime.config.min.date = date.date;
            endDateTime.config.min.hours = date.hours;
            endDateTime.config.min.minutes = date.minutes;
            endDateTime.config.min.seconds = date.seconds;

            // var endDate = getMaxEndDateTime(date);
            // endDateTime.config.max.year = endDate.getFullYear();
            // endDateTime.config.max.month = endDate.getMonth();
            // endDateTime.config.max.date = endDate.getDate();
            // endDateTime.config.max.hours = endDate.getHours();
            // endDateTime.config.max.minutes = endDate.getMinutes();
            // endDateTime.config.max.seconds = endDate.getSeconds();
          } else {
            endDateTime.config.min.year = '';
            endDateTime.config.min.month = '';
            endDateTime.config.min.date = '';
            endDateTime.config.min.hours = '';
            endDateTime.config.min.minutes = '';
            endDateTime.config.min.seconds = '';

            endDateTime.config.max.year = '';
            endDateTime.config.max.month = '';
            endDateTime.config.max.date = '';
            endDateTime.config.max.hours = '';
            endDateTime.config.max.minutes = '';
            endDateTime.config.max.seconds = '';
          }
        }
      });
      var endDateTime = laydate.render({
        elem: '#' + endDateId,
        min: $('#' + startDateId).val(),
        lang: 'en',
        theme: 'molv',
        format: 'yyyy-MM-dd HH:mm',
        type: 'datetime',
        btns: ['clear', 'now', 'confirm'],
        trigger: 'click',
        done: function (value, date) {
          // 开始时间小于结束时间
          if (value !== '') {
            startDateTime.config.max.year = date.year;
            startDateTime.config.max.month = date.month - 1;
            startDateTime.config.max.date = date.date;
            startDateTime.config.max.hours = date.hours;
            startDateTime.config.max.minutes = date.minutes;
            startDateTime.config.max.seconds = date.seconds;
          } else {
            startDateTime.config.max.year = '';
            startDateTime.config.max.month = '';
            startDateTime.config.max.date = '';
            startDateTime.config.max.hours = '';
            startDateTime.config.max.minutes = '';
            startDateTime.config.max.seconds = '';
          }
        }
      });
    });
  }

  this.renderDatePicker = function (id) {
    layui.use('laydate', function () {
      var laydate = layui.laydate;
      var dateTimePicker = laydate.render({
        elem: '#' + id,
        max: 365,
        theme: 'molv',
        lang: 'en',
        format: 'dd/MM/yyyy',
        type: 'datetime',
        btns: ['clear', 'now', 'confirm'],
        trigger: 'click'
      });
    });
  }

  this.renderDateRangePicker =  function (startDateId, endDateId) {
    layui.use('laydate', function () {
      var laydate = layui.laydate;
      var startDateTime = laydate.render({
        elem: '#' + startDateId,
        theme: 'molv',
        lang: 'en',
        format: 'dd/MM/yyyy',
        type: 'datetime',
        btns: ['clear', 'now', 'confirm'],
        trigger: 'click',
        done: function (value, date) {
          // 结束时间大于开始时间
          if (value !== '') {
            endDateTime.config.min.year = date.year;
            endDateTime.config.min.month = date.month - 1;
            endDateTime.config.min.date = date.date;
            endDateTime.config.min.hours = date.hours;
            endDateTime.config.min.minutes = date.minutes;
            endDateTime.config.min.seconds = date.seconds;

            // var endDate = getMaxEndDateTime(date);
            // endDateTime.config.max.year = endDate.getFullYear();
            // endDateTime.config.max.month = endDate.getMonth();
            // endDateTime.config.max.date = endDate.getDate();
            // endDateTime.config.max.hours = endDate.getHours();
            // endDateTime.config.max.minutes = endDate.getMinutes();
            // endDateTime.config.max.seconds = endDate.getSeconds();
          } else {
            endDateTime.config.min.year = '';
            endDateTime.config.min.month = '';
            endDateTime.config.min.date = '';
            endDateTime.config.min.hours = '';
            endDateTime.config.min.minutes = '';
            endDateTime.config.min.seconds = '';

            endDateTime.config.max.year = '';
            endDateTime.config.max.month = '';
            endDateTime.config.max.date = '';
            endDateTime.config.max.hours = '';
            endDateTime.config.max.minutes = '';
            endDateTime.config.max.seconds = '';
          }
        }
      });
      var endDateTime = laydate.render({
        elem: '#' + endDateId,
        min: $('#' + startDateId).val(),
        lang: 'en',
        theme: 'molv',
        format: 'dd/MM/yyyy',
        type: 'datetime',
        btns: ['clear', 'now', 'confirm'],
        trigger: 'click',
        done: function (value, date) {
          // 开始时间小于结束时间
          if (value !== '') {
            startDateTime.config.max.year = date.year;
            startDateTime.config.max.month = date.month - 1;
            startDateTime.config.max.date = date.date;
            startDateTime.config.max.hours = date.hours;
            startDateTime.config.max.minutes = date.minutes;
            startDateTime.config.max.seconds = date.seconds;
          } else {
            startDateTime.config.max.year = '';
            startDateTime.config.max.month = '';
            startDateTime.config.max.date = '';
            startDateTime.config.max.hours = '';
            startDateTime.config.max.minutes = '';
            startDateTime.config.max.seconds = '';
          }
        }
      });
    });
  }
  this.getOptions = function (form, qnId) {
    let optionList = form.formQnDictList[qnId];
    console.log(optionList);
    return optionList;
  }


  return {
    //render form
    renderForm: this.renderForm,
    
    //render qn
    renderQn: this.renderQn,

    //single dateTimepicker
    renderDatetimePicker: this.renderDatetimePicker,

    //date range picker
    renderDatetimeRangePicker: this.renderDatetimeRangePicker,

    //get optionList for radio, checkbox and dropdown
    getOptions: this.getOptions

  }
}();