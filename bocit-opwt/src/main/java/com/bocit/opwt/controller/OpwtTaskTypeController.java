package com.bocit.opwt.controller;

import java.util.List;

import com.bocit.framework.util.ShiroUtils;
import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.service.IOpwtTaskDetailService;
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
import com.bocit.opwt.domain.OpwtTaskType;
import com.bocit.opwt.service.IOpwtTaskTypeService;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Controller
@RequestMapping("/opwt/opwtTaskType")
public class OpwtTaskTypeController extends BaseController
{
    private String prefix = "opwt/opwtTaskType";
	
	@Autowired
	private IOpwtTaskTypeService opwtTaskTypeService;
	
	@RequiresPermissions("opwt:opwtTaskType:view")
	@GetMapping()
	public String opwtTaskType()
	{
	    return prefix + "/opwtTaskType";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("opwt:opwtTaskType:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(OpwtTaskType opwtTaskType)
	{
		startPage();
        List<OpwtTaskType> list = opwtTaskTypeService.selectOpwtTaskTypeList(opwtTaskType);
		return getDataTable(list);
	}

	/**
	 * 查询列表by id
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:list")
	@GetMapping("/detail/{id}")
	public String list(@PathVariable("id") Integer id, ModelMap mmap) {
		OpwtTaskType opwtTaskType = opwtTaskTypeService.selectOpwtTaskTypeById(id);
		mmap.put("opwtTaskType", opwtTaskType);
		return  "opwt/opwtTaskDetail/opwtTaskDetail";
	}


	/**
	 * 导出列表
	 */
	@RequiresPermissions("opwt:opwtTaskType:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(OpwtTaskType opwtTaskType)
    {
    	List<OpwtTaskType> list = opwtTaskTypeService.selectOpwtTaskTypeList(opwtTaskType);
        ExcelUtil<OpwtTaskType> util = new ExcelUtil<OpwtTaskType>(OpwtTaskType.class);
        return util.exportExcel(list, "opwtTaskType");
    }
	
	/**
	 * 新增
	 */
	@GetMapping("/add")
	public String add(ModelMap mmap)
	{
		String userName = ShiroUtils.getSysUser().getUserName();
		mmap.put("userName", userName);
	    return prefix + "/add";
	}
	
	/**
	 * 新增保存
	 */
	@RequiresPermissions("opwt:opwtTaskType:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(OpwtTaskType opwtTaskType)
	{		
		return toAjax(opwtTaskTypeService.insertOpwtTaskType(opwtTaskType));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		OpwtTaskType opwtTaskType = opwtTaskTypeService.selectOpwtTaskTypeById(id);
		mmap.put("opwtTaskType", opwtTaskType);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("opwt:opwtTaskType:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(OpwtTaskType opwtTaskType)
	{		
		return toAjax(opwtTaskTypeService.updateOpwtTaskType(opwtTaskType));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("opwt:opwtTaskType:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(opwtTaskTypeService.deleteOpwtTaskTypeByIds(ids));
	}
	
}