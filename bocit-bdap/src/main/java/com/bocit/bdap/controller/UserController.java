package com.bocit.bdap.controller;

import java.util.List;

import com.bocit.bdap.domain.BdapSysUser;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import com.bocit.bdap.service.BdapUserService;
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
 * @date 2021-04-26
 */
@Controller
@RequestMapping("/serverroom/sysUser")
public class UserController extends BaseController
{
    private String prefix = "serverroom/sysUser";
	
	@Autowired
	private BdapUserService sysBdapUserService;
	
	@RequiresPermissions("serverroom:sysUser:view")
	@GetMapping()
	public String sysUser()
	{
	    return prefix + "/sysUser";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("serverroom:sysUser:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(BdapSysUser bdapSysUser)
	{
		startPage();
        List<BdapSysUser> list = sysBdapUserService.selectSysUserList(bdapSysUser);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("serverroom:sysUser:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapSysUser bdapSysUser)
    {
    	List<BdapSysUser> list = sysBdapUserService.selectSysUserList(bdapSysUser);
        ExcelUtil<BdapSysUser> util = new ExcelUtil<BdapSysUser>(BdapSysUser.class);
        return util.exportExcel(list, "sysUser");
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
	@RequiresPermissions("serverroom:sysUser:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(BdapSysUser bdapSysUser)
	{		
		return toAjax(sysBdapUserService.insertSysUser(bdapSysUser));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{userId}")
	public String edit(@PathVariable("userId") Long userId, ModelMap mmap)
	{
		BdapSysUser bdapSysUser = sysBdapUserService.selectSysUserById(userId);
		mmap.put("sysUser", bdapSysUser);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("serverroom:sysUser:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(BdapSysUser bdapSysUser)
	{		
		return toAjax(sysBdapUserService.updateSysUser(bdapSysUser));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("serverroom:sysUser:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(sysBdapUserService.deleteSysUserByIds(ids));
	}
	
}