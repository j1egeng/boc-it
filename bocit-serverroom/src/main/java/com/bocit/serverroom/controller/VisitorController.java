package com.bocit.serverroom.controller;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import com.bocit.common.enums.ConfigKey;
import com.bocit.framework.web.service.ConfigService;
import com.bocit.framework.web.service.DictService;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysConfigService;
import com.bocit.system.service.ISysDictDataService;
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
import com.bocit.common.constant.AppointConstants;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.enums.VisitorStatus;
import com.bocit.serverroom.domain.Visitor;
import com.bocit.serverroom.service.IVisitorService;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.DateUtils;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.util.ShiroUtils;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Controller
@RequestMapping("/serverroom/visitor")
public class VisitorController extends BaseController
{
    private String prefix = "serverroom/visitor";
	
	@Autowired
	private IVisitorService visitorService;

	@RequiresPermissions("serverroom:visitor:view")
	@GetMapping()
	public String visitor()
	{
	    return prefix + "/visitor";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("srac:app:view")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(Visitor visitor)
	{
		startPage();
        List<Visitor> list = visitorService.selectVisitorList(visitor);
		return getDataTable(list);
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("srac:appChk:view")
	@GetMapping("/checkIn")
	public String checkIn()
	{
		return prefix + "/checkIn";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("srac:appChk:view")
	@PostMapping("/checkInList")
	@ResponseBody
	public TableDataInfo checkInList(Visitor visitor)
	{
		startPage();
		visitor.getParams().put("beginTime", 
				LocalDate.now().minusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE));
		visitor.getParams().put("endTime", 
				LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE));
		visitor.getParams().put("checkinFlag", "1");
		SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
		//2022-0329 运维任务清单优化
		//2022-0404 server room visiting管理
		//查找当前用户是否具有运维零时角色，角色opwt_temp用户只能查看Katong机房,
		boolean isOpwtTemp= user.getRoles().stream().filter(o -> o.getRoleKey().equals("opwt_temp")).findAny().isPresent();
		if(isOpwtTemp)
			visitor.setLocation("KT");

        List<Visitor> list = visitorService.selectVisitorList(visitor);
		return getDataTable(list);
	}
	
	/**
	 * View visitor detail
	 */
	@RequiresPermissions("srac:appChk:view")
	@GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Integer id, ModelMap mmap)
    {
		Visitor visitor = visitorService.selectVisitorById(id);
		mmap.put("visitor", visitor);
        return prefix + "/detailCheckIn";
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
	 * 导出列表
	 */
	@RequiresPermissions("srac:appChk:view")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(Visitor visitor)
    {
    	List<Visitor> list = visitorService.selectVisitorList(visitor);
        ExcelUtil<Visitor> util = new ExcelUtil<Visitor>(Visitor.class);
        return util.exportExcel(list, "visitor");
    }
	
	/**
	 * 新增
	 */
	@GetMapping("/add")
	public String add()
	{
	    return prefix + "/add";
	}
	
	/**
	 * 新增保存
	 */
	@RequiresPermissions("srac:appChk:view")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/process")
	@ResponseBody
	public AjaxResult process(Visitor visitor)
	{	
		if (VisitorStatus.CHECK_IN.getInfo().equals(visitor.getPhase())) {
			visitor.setActualIn(DateUtils.getNowDate());
			visitor.getParams().put(AppointConstants.OPERATION, AppointConstants.CHECKED_IN);
		}
		else if (VisitorStatus.CHECK_OUT.getInfo().equals(visitor.getPhase())) {
			visitor.setActualOut(DateUtils.getNowDate());
			visitor.getParams().put(AppointConstants.OPERATION, AppointConstants.CHECKED_OUT);
		}
		else if (VisitorStatus.CANCELLED.getInfo().equals(visitor.getPhase())) {
			visitor.getParams().put(AppointConstants.OPERATION, AppointConstants.CANCELLED);
		}
		
		visitor.setUpdateBy(ShiroUtils.getLoginName());
		visitor.getParams().put(AppointConstants.OPERATED_BY, ShiroUtils.getUserId().toString());
		return toAjax(visitorService.updateVisitor(visitor));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		Visitor visitor = visitorService.selectVisitorById(id);
		mmap.put("visitor", visitor);
	    return prefix + "/edit";
	}
	
}