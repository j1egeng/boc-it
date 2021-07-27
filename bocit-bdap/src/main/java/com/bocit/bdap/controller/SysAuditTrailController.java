package com.bocit.bdap.controller;

import java.util.List;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import com.bocit.bdap.domain.SysAuditTrail;
import com.bocit.bdap.service.ISysAuditTrailService;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Controller
@RequestMapping("/serverroom/sysAuditTrail")
public class SysAuditTrailController extends BaseController
{
    private String prefix = "serverroom/sysAuditTrail";
	
	@Autowired
	private ISysAuditTrailService sysAuditTrailService;
	
	@RequiresPermissions("serverroom:sysAuditTrail:view")
	@GetMapping()
	public String sysAuditTrail()
	{
	    return prefix + "/sysAuditTrail";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("serverroom:sysAuditTrail:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(SysAuditTrail sysAuditTrail)
	{
		startPage();
        List<SysAuditTrail> list = sysAuditTrailService.selectSysAuditTrailList(sysAuditTrail);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("serverroom:sysAuditTrail:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(SysAuditTrail sysAuditTrail)
    {
    	List<SysAuditTrail> list = sysAuditTrailService.selectSysAuditTrailList(sysAuditTrail);
        ExcelUtil<SysAuditTrail> util = new ExcelUtil<SysAuditTrail>(SysAuditTrail.class);
        return util.exportExcel(list, "sysAuditTrail");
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
	@RequiresPermissions("serverroom:sysAuditTrail:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(SysAuditTrail sysAuditTrail)
	{		
		return toAjax(sysAuditTrailService.insertSysAuditTrail(sysAuditTrail));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		SysAuditTrail sysAuditTrail = sysAuditTrailService.selectSysAuditTrailById(id);
		mmap.put("sysAuditTrail", sysAuditTrail);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("serverroom:sysAuditTrail:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(SysAuditTrail sysAuditTrail)
	{		
		return toAjax(sysAuditTrailService.updateSysAuditTrail(sysAuditTrail));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("serverroom:sysAuditTrail:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(sysAuditTrailService.deleteSysAuditTrailByIds(ids));
	}
	
}