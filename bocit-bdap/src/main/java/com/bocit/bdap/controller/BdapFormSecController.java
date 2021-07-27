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

import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.bdap.service.IBdapFormSecService;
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
@RequestMapping("/serverroom/bdapFormSec")
public class BdapFormSecController extends BaseController
{
    private String prefix = "serverroom/bdapFormSec";
	
	@Autowired
	private IBdapFormSecService bdapFormSecService;
	
	@RequiresPermissions("serverroom:bdapFormSec:view")
	@GetMapping()
	public String bdapFormSec()
	{
	    return prefix + "/bdapFormSec";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("serverroom:bdapFormSec:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(BdapFormSec bdapFormSec)
	{
		startPage();
        List<BdapFormSec> list = bdapFormSecService.selectBdapFormSecList(bdapFormSec);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("serverroom:bdapFormSec:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapFormSec bdapFormSec)
    {
    	List<BdapFormSec> list = bdapFormSecService.selectBdapFormSecList(bdapFormSec);
        ExcelUtil<BdapFormSec> util = new ExcelUtil<BdapFormSec>(BdapFormSec.class);
        return util.exportExcel(list, "bdapFormSec");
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
	@RequiresPermissions("serverroom:bdapFormSec:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(BdapFormSec bdapFormSec)
	{		
		return toAjax(bdapFormSecService.insertBdapFormSec(bdapFormSec));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Long id, ModelMap mmap)
	{
		BdapFormSec bdapFormSec = bdapFormSecService.selectBdapFormSecById(id);
		mmap.put("bdapFormSec", bdapFormSec);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("serverroom:bdapFormSec:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(BdapFormSec bdapFormSec)
	{		
		return toAjax(bdapFormSecService.updateBdapFormSec(bdapFormSec));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("serverroom:bdapFormSec:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(bdapFormSecService.deleteBdapFormSecByIds(ids));
	}
	
}