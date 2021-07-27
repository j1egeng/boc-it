package com.bocit.serverroom.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import com.bocit.common.annotation.Log;
import com.bocit.common.constant.AppointConstants;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.enums.AppointRole;
import com.bocit.common.enums.AppointStatus;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.enums.RoleKey;
import com.bocit.common.enums.UserStatus;
import com.bocit.common.enums.UserType;
import com.bocit.common.utils.DateUtils;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.framework.web.service.DictService;
import com.bocit.framework.web.service.PermissionService;
import com.bocit.serverroom.domain.Appoint;
import com.bocit.serverroom.service.IAppointService;
import com.bocit.system.domain.SysDictData;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysUserService;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Controller
@RequestMapping("/serverroom/appoint")
public class AppointController extends BaseController
{
	private static final Logger log = LoggerFactory.getLogger(AppointController.class);
	
    private String prefix = "serverroom/appoint";
	
	@Autowired
	private IAppointService appointService;
	
    @Autowired
    private ISysUserService userService;
    
    @Autowired
    private DictService dictService;
    
    @Autowired
    private PermissionService permissonService;
	
	@RequiresPermissions("srac:app:view")
	@GetMapping()
	public String appoint(ModelMap mmap)
	{
    	mmap.put("dictData", getAppointActions(dictService.getType("srac_appoint_action")));
	    return prefix + "/appoint";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("srac:app:view")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(Appoint appoint)
	{
		startPage();
		appoint.setApplicantId(ShiroUtils.getUserId());
		log.info("appoint.getAppStatus" + appoint.getAppStatus());
		log.info("appoint.actionRel: " + appoint.getActionRel());
        List<Appoint> list = appointService.selectAppointList(appoint);
		return getDataTable(list);
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("srac:appAppro:view")
	@PostMapping("/approvalList")
	@ResponseBody
	public TableDataInfo approvalList(Appoint appoint)
	{
		startPage();
        List<Appoint> list = appointService.selectAppointList(appoint);
		return getDataTable(list);
	}
	
	/**
	 * Declaration
	 */
	@GetMapping("/decl")
	public String decl()
	{
	    return prefix + "/decl";
	}
	
	/**
	 * View appointment details
	 */
	@RequiresPermissions("srac:app:view")
	@GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Integer id, ModelMap mmap)
    {
        mmap.put("appoint", appointService.selectAppointById(id));
        return prefix + "/detail";
    }
	
	/**
	 * View appointment details
	 */
	@RequiresPermissions("srac:appAppro:view")
	@GetMapping("/detailAppro/{id}")
    public String detailAppro(@PathVariable("id") Integer id, ModelMap mmap)
    {
        mmap.put("appoint", appointService.selectAppointById(id));
        return prefix + "/detailAppro";
    }
	
	/**
	 * View appointment details
	 */
	@RequiresPermissions("srac:appAppro:view")
	@GetMapping("/approve")
    public String approve(ModelMap mmap)
    {
		Appoint appoint = new Appoint();
		appoint.setActionOfficer(ShiroUtils.getUserId());
        mmap.put("appoint", appointService.selectAppointList(appoint));
        return prefix + "/approve";
    }
	
	/**
	 * Approve appointments
	 */
	@RequiresPermissions("srac:appAppro:view")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/processAll")
	@ResponseBody
	public AjaxResult processAll(String ids, String actionStatus)
    {
		String userName = ShiroUtils.getLoginName();
		Long actionOfficer = ShiroUtils.getUserId();
		return toAjax(appointService.processAppointByIds(ids, actionStatus, userName, actionOfficer));
    }
	
	/**
	 * New Appointment
	 */
	@RequiresPermissions("srac:app:add")
	@GetMapping("/add")
	public String add(ModelMap mmap)
	{
		SysUser user = new SysUser();
		user.setUserType(UserType.LDAP_ACCOUNT.getCode());
		user.setStatus(UserStatus.OK.getCode());
		user.getParams().put(AppointConstants.SORT_BY, "user_name");
		
		mmap.put("users", userService.selectUserList(user));
		
	    return prefix + "/add";
	}
	
	/**
	 *  New Urgent Appointment
	 */
	@RequiresPermissions("srac:appUrgent:add")
	@GetMapping("/addUrgent")
	public String addUrgent(ModelMap mmap)
	{
		SysUser user = new SysUser();
		user.setUserType(UserType.LDAP_ACCOUNT.getCode());
		user.setStatus(UserStatus.OK.getCode());
		user.getParams().put(AppointConstants.SORT_BY, "user_name");
		
		mmap.put("users", userService.selectUserList(user));
		mmap.put("officers", userService.selectUserListByRoleKey(
				RoleKey.APPOINT_APPROVER.getInfo()));
		
	    return prefix + "/addUrgent";
	}
	
	/**
	 * 新增保存
	 */
	@Log(title = "Add Appointment", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(Appoint appoint)
	{		
		log.debug("Appoint: " + appoint);
		log.debug("Appoint.getIntendedIn(): " + appoint.getIntendedIn());
		appoint.setCreateBy(ShiroUtils.getLoginName());
		appoint.setAppStatus(AppointStatus.APPLIED.getInfo());
		appoint.setApplicantId(ShiroUtils.getUserId());
		
		if (appoint.getIntendedIn().compareTo(appoint.getIntendedOut()) >= 0) {
			return error("Intended Out Date should be later than Intended In Date.");
		}
		
		return toAjax(appointService.insertAppoint(appoint));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		Appoint appoint = appointService.selectAppointById(id);
		mmap.put("appoint", appoint);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("srac:appoint:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(Appoint appoint)
	{		
		return toAjax(appointService.updateAppoint(appoint));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("srac:appoint:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(Integer ids)
	{		
		Appoint appoint = new Appoint();
		appoint.setId(ids);
		appoint.setUpdateBy(ShiroUtils.getLoginName());
		appoint.setUpdateTime(DateUtils.getNowDate());
		appoint.setAppStatus(AppointStatus.CANCELLED.getInfo());
		return toAjax(appointService.updateAppoint(appoint));
	}
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("srac:appoint:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(Appoint appoint)
    {
    	List<Appoint> list = appointService.selectAppointList(appoint);
        ExcelUtil<Appoint> util = new ExcelUtil<Appoint>(Appoint.class);
        return util.exportExcel(list, "appoint");
    }
	
	private List<SysDictData> getAppointActions(List<SysDictData> actions) {
		List<SysDictData> dictData = new ArrayList<>();
		
		if (permissonService.hasRoleOperator(AppointRole.APPLICANT.getInfo()) ||
				permissonService.hasRoleOperator(AppointRole.ADMIN.getInfo())) {
			dictData.addAll(actions.stream()
			    .filter(a -> a.getCssClass().contains(AppointRole.APPLICANT.getInfo()))
			    .collect(Collectors.toList()));
		}
		
		if (permissonService.hasRoleOperator(AppointRole.APPROVER.getInfo()) ||
				permissonService.hasRoleOperator(AppointRole.ADMIN.getInfo())) {
			dictData.addAll(actions.stream()
			    .filter(a -> a.getCssClass().contains(AppointRole.APPROVER.getInfo()))
			    .collect(Collectors.toList()));
		}
		
		if (permissonService.hasRoleOperator(AppointRole.OPERATOR.getInfo()) ||
				permissonService.hasRoleOperator(AppointRole.ADMIN.getInfo())) {
			dictData.addAll(actions.stream()
			    .filter(a -> a.getCssClass().contains(AppointRole.OPERATOR.getInfo()))
			    .collect(Collectors.toList()));
		}
		
		return dictData;
	}
}