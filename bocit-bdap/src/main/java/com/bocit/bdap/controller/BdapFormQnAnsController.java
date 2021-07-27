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

import com.bocit.bdap.domain.BdapFormQnAns;
import com.bocit.bdap.service.IBdapFormQnAnsService;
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
@RequestMapping("/serverroom/bdapFormQnAns")
public class BdapFormQnAnsController extends BaseController
{
    private String prefix = "serverroom/bdapFormQnAns";
	
	@Autowired
	private IBdapFormQnAnsService bdapFormQnAnsService;
	
	@RequiresPermissions("serverroom:bdapFormQnAns:view")
	@GetMapping()
	public String bdapFormQnAns()
	{
	    return prefix + "/bdapFormQnAns";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("serverroom:bdapFormQnAns:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(BdapFormQnAns bdapFormQnAns)
	{
		startPage();
        List<BdapFormQnAns> list = bdapFormQnAnsService.selectBdapFormQnAnsList(bdapFormQnAns);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("serverroom:bdapFormQnAns:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapFormQnAns bdapFormQnAns)
    {
    	List<BdapFormQnAns> list = bdapFormQnAnsService.selectBdapFormQnAnsList(bdapFormQnAns);
        ExcelUtil<BdapFormQnAns> util = new ExcelUtil<BdapFormQnAns>(BdapFormQnAns.class);
        return util.exportExcel(list, "bdapFormQnAns");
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
	@RequiresPermissions("serverroom:bdapFormQnAns:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(BdapFormQnAns bdapFormQnAns)
	{		
		return toAjax(bdapFormQnAnsService.insertBdapFormQnAns(bdapFormQnAns));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Long id, ModelMap mmap)
	{
		BdapFormQnAns bdapFormQnAns = bdapFormQnAnsService.selectBdapFormQnAnsById(id);
		mmap.put("bdapFormQnAns", bdapFormQnAns);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("serverroom:bdapFormQnAns:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(BdapFormQnAns bdapFormQnAns)
	{		
		return toAjax(bdapFormQnAnsService.updateBdapFormQnAns(bdapFormQnAns));
	}
	
	
}