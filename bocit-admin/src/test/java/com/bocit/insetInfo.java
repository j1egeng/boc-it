package com.bocit;

import com.bocit.opwt.domain.OpwtApp;
import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.domain.OpwtTaskType;
import com.bocit.opwt.mapper.OpwtAppMapper;
import com.bocit.opwt.service.IOpwtAppService;
import com.bocit.opwt.service.IOpwtTaskDetailService;
import com.bocit.opwt.service.IOpwtTaskTypeService;
import com.bocit.opwt.util.DateConvention;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit4.SpringRunner;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.Calendar;
import java.util.Date;

@RunWith(SpringRunner.class)
@SpringBootTest(classes = BocITApplication.class)
public class insetInfo {
    @Autowired
    IOpwtTaskTypeService opwtTaskTypeService;

    @Autowired
    private IOpwtAppService opwtAppService;

    @Autowired
    IOpwtTaskDetailService opwtTaskDetailService;

    @Autowired
    OpwtAppMapper opwtAppMapper;

    @Test
    public void insertToTaskType(){
        OpwtTaskType taskType=new OpwtTaskType();
        taskType.setCreatedBy("admin");
        taskType.setCreatedTime(new Date());
        taskType.setStatus("A");
        taskType.setTitle("Daily Task(Working Day)");
        taskType.setVersion(1);
        opwtTaskTypeService.insertOpwtTaskType(taskType);
    }

    @Test
    public void insertToTaskType2(){
        OpwtTaskType taskType=new OpwtTaskType();
        taskType.setCreatedBy("admin");
        taskType.setCreatedTime(new Date());
        taskType.setStatus("A");
        taskType.setTitle("Daily Task(Non Working Day) ");
        taskType.setVersion(1);
        opwtTaskTypeService.insertOpwtTaskType(taskType);
    }

    @Test
    public void insertToTaskDetail(){
        OpwtTaskDetail taskDetail=new OpwtTaskDetail();
        taskDetail.setCreatedBy(1L);
        taskDetail.setCreatedTime(new Date());
        taskDetail.setStatus("A");
        taskDetail.setTaskTypeId(1);
        taskDetail.setVersion(1);
        taskDetail.setDetail("1.检查网银代缴费文本是否正常传送至AXS 服务器\n" +
                "Click Axs File Manage to check BOC2AXSYYYYMMDD Is present and the Status is “Send AXS Successful”.\n" +
                "2.检查网银代缴费返盘文本是否正常从AXS 传送至BOC服务器 (当日的)\n" +
                "a) Ensure below files are at  \\\\21.235.0.66\\data\\AXS\\AXS2BOC\\:\n" +
                "AXS2BOC2YYYYMMDD ,       K51_BOC_YYYYMMDD.exp.txt\n" +
                " b)Ensure  AXS2BOCYYYYMMDD  at  \\\\21.235.0.32\\zaxs\\In  folder. ");
        taskDetail.setStartTime("7:30");
        taskDetail.setEndTime("8:00");
        opwtTaskDetailService.insertOpwtTaskDetail(taskDetail);
    }

    @Test
    public void print(){
        OpwtApp opwtApp = opwtAppService.selectOpwtAppById(1);
        String s = DateConvention.dateToString(opwtApp.getTaskDate(), "yyyy-MM-dd");
        String s1 = LocalDate.now().toString();
        System.out.println(s);
        System.out.println(s1);
        System.out.println(s.equals(s1));
    }

    @Test
    public void compareDate() throws ParseException {
        String s1 = LocalDate.now().toString();
        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy-MM-dd");//注意月份是MM
        Date date = simpleDateFormat.parse(s1);
//        String s = DateConvention.dateToString(s1, "yyyy-MM-dd");
//        System.out.println(s);
//        System.out.println(s1);
        System.out.println(date);
    }

    @Test
    public void insertToTaskDetail2(){
        OpwtTaskDetail taskDetail=new OpwtTaskDetail();
        taskDetail.setCreatedBy(1L);
        taskDetail.setCreatedTime(new Date());
        taskDetail.setStatus("A");
        taskDetail.setTaskTypeId(5);
        taskDetail.setVersion(1);
        taskDetail.setDetail("Connection Monitor 监控-每两个小时，一旦有出现异常，即刻通知系统网络团队");
        taskDetail.setStartTime("23:00");
        taskDetail.setEndTime("23:00");
        opwtTaskDetailService.insertOpwtTaskDetail(taskDetail);

    }

}
