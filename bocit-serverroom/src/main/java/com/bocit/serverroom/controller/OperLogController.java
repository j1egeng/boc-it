package com.bocit.serverroom.controller;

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
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.serverroom.domain.OperLog;
import com.bocit.serverroom.service.IOperLogService;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Controller
@RequestMapping("/serverroom/operLog")
public class OperLogController extends BaseController
{
    private String prefix = "serverroom/operLog";
	
	@Autowired
	private IOperLogService operLogService;
	
	@RequiresPermissions("serverroom:operLog:view")
	@GetMapping()
	public String operLog()
	{
	    return prefix + "/operLog";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("serverroom:operLog:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(OperLog operLog)
	{
		startPage();
        List<OperLog> list = operLogService.selectOperLogList(operLog);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("serverroom:operLog:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(OperLog operLog)
    {
    	List<OperLog> list = operLogService.selectOperLogList(operLog);
        ExcelUtil<OperLog> util = new ExcelUtil<OperLog>(OperLog.class);
        return util.exportExcel(list, "operLog");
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
	@RequiresPermissions("serverroom:operLog:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(OperLog operLog)
	{		
		return toAjax(operLogService.insertOperLog(operLog));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		OperLog operLog = operLogService.selectOperLogById(id);
		mmap.put("operLog", operLog);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("serverroom:operLog:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(OperLog operLog)
	{		
		return toAjax(operLogService.updateOperLog(operLog));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("serverroom:operLog:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(operLogService.deleteOperLogByIds(ids));
	}
	
}