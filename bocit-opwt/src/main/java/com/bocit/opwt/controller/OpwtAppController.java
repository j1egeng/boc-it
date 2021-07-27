package com.bocit.opwt.controller;

import java.text.ParseException;
import java.util.Date;
import java.util.List;
import java.util.Set;

import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.domain.OpwtTaskType;
import com.bocit.opwt.enums.OpwtAppStatus;
import com.bocit.opwt.service.IOpwtTaskDetailService;
import com.bocit.opwt.service.IOpwtTaskTypeService;
import com.bocit.opwt.util.DateConvention;
import com.bocit.system.domain.SysUser;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.opwt.domain.OpwtApp;
import com.bocit.opwt.domain.OpwtAppTask;
import com.bocit.opwt.entity.vo.OpwtAppTaskVo;
import com.bocit.opwt.service.IOpwtAppService;
import com.bocit.opwt.service.IOpwtAppTaskService;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.framework.util.ShiroUtils;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Controller
@RequestMapping("/opwt/opwtApp")
public class OpwtAppController extends BaseController
{
    private String prefix = "opwt/opwtApp";
	
	@Autowired
	private IOpwtAppService opwtAppService;

	@Autowired
	private IOpwtTaskTypeService opwtTaskTypeService;
	
	@Autowired
	private IOpwtAppTaskService opwtAppTaskService;


	@Autowired
	private IOpwtTaskDetailService opwtTaskDetailService;
	
	@Autowired
	private UserRealm userRealm;
	
	@GetMapping()
	public String opwtApp()
	{
	    return prefix + "/opwtApp";
	}
	
	/**
	 * 查询列表
	 */
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(OpwtApp opwtApp) throws ParseException {
		startPage();
		List<OpwtApp> list;

		if(opwtApp.getParams().get("startTime")!=null){
			Date startTime = DateConvention.getTodayDateForCompare((String) opwtApp.getParams().get("startTime"));
			Date endTime = DateConvention.getTodayDateForCompare((String) opwtApp.getParams().get("endTime"));
			list = opwtAppService.selectOpwtAppListByDate(startTime,endTime);
		}else {
			 list = opwtAppService.selectOpwtAppList(opwtApp);

		}
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(OpwtApp opwtApp)
    {
    	List<OpwtApp> list = opwtAppService.selectOpwtAppList(opwtApp);
        ExcelUtil<OpwtApp> util = new ExcelUtil<OpwtApp>(OpwtApp.class);
        return util.exportExcel(list, "opwtApp");
    }
	
	/**
	 * 新增
	 */
	@GetMapping("/add")
	public String add(ModelMap map)
	{
		OpwtTaskType opwtTaskType=new OpwtTaskType();
		List<OpwtTaskType> opwtTaskTypes = opwtTaskTypeService.selectOpwtTaskTypeList(opwtTaskType);
		map.put("opwtTaskTypes", opwtTaskTypes);
		return prefix + "/add";
	}
	
	/**
	 * 新增保存
	 */
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(OpwtApp opwtApp, Date date) throws ParseException {
		SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
		opwtApp.setCreatedBy(user.getUserId());
		opwtApp.setCreatedTime(new Date());
		opwtApp.setStatus(OpwtAppStatus.ACTIVE.getCode());
		opwtApp.setTaskDate(date);
		opwtApp.setVersion(1);
		String refNo = opwtAppService.getRefNoForOpwt();
		opwtApp.setRefNo(refNo);
		int id = opwtAppService.insertOpwtApp(opwtApp);
		if(id==0){
			return AjaxResult.error("Tasklist of the selected date has already been created.");
		}
		List<OpwtTaskDetail> opwtTaskDetails = opwtTaskDetailService.selectOpwtTaskDetailList(new OpwtTaskDetail());
		for (OpwtTaskDetail opwtTaskDetail : opwtTaskDetails) {
			if(!opwtTaskDetail.getTaskTypeId().equals(opwtApp.getTaskTypeId())){
				continue;
			}
			OpwtAppTask opwtAppTask=new OpwtAppTask();
			opwtAppTask.setTaskDetailId(opwtTaskDetail.getId());
			if(opwtTaskDetail.getRemark() != null) {
				opwtAppTask.setRemark(opwtTaskDetail.getRemark());
			}
			opwtAppTask.setAppId(id);
			opwtAppTask.setCreatedBy(user.getUserName());
			opwtAppTask.setCreatedTime(new Date());
			opwtAppTask.setVersion(1);
			opwtAppTaskService.insertOpwtAppTask(opwtAppTask);
		}
		return AjaxResult.success();
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		OpwtApp opwtApp = opwtAppService.selectOpwtAppById(id);
		OpwtTaskType opwtTaskType=new OpwtTaskType();
		List<OpwtTaskType> opwtTaskTypes = opwtTaskTypeService.selectOpwtTaskTypeList(opwtTaskType);
		mmap.put("opwtTaskTypes", opwtTaskTypes);
		mmap.put("opwtApp", opwtApp);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(OpwtApp opwtApp, Date taskDate)
	{		
		OpwtApp opwt = opwtAppService.selectOpwtAppById(opwtApp.getId());
		opwt.setTaskDate(taskDate);
		opwt.setTaskTypeId(opwtApp.getTaskTypeId());
		return toAjax(opwtAppService.updateOpwtApp(opwt));
	}
	
	/**
	 * 删除
	 */
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{
		List<OpwtAppTask> opwtApps = opwtAppTaskService.selectOpwtTaskDetailListByAppId(Integer.parseInt(ids));
		for (OpwtAppTask opwtApp : opwtApps) {
			opwtAppTaskService.deleteOpwtAppTaskByIds(opwtApp.getId().toString());
		}
		return toAjax(opwtAppService.deleteOpwtAppByIds(ids));
	}
	
	/**
	 * show task page
	 */
	@GetMapping("/task/{id}")
	public String task(@PathVariable("id") Integer id, ModelMap mmap)
	{
		OpwtApp opwtApp = opwtAppService.selectOpwtAppById(id);
		List<OpwtAppTaskVo> appTaskVoList = opwtAppTaskService.listOpwtAppTaskVoByAppId(id);
		String userName = ShiroUtils.getSysUser().getUserName();
		Set<String> roles = userRealm.geAuthorizationInfo(SecurityUtils.getSubject().getPrincipals());
		boolean checkerPerms = false;
		for(String role: roles) {
			if(("opwt_checker").equals(role)) {
				checkerPerms = true;
				break;
			}
		}
		mmap.put("opwtApp", opwtApp);
		mmap.put("appTaskVoList", appTaskVoList);
		mmap.put("userName", userName);
		mmap.put("checkerPerms", checkerPerms);
	    return prefix + "/task";
	}
	
}