package com.bocit.opwt.controller;

import java.util.Date;
import java.util.List;

import com.bocit.framework.util.ShiroUtils;
import com.bocit.opwt.domain.OpwtApp;
import com.bocit.opwt.service.IOpwtTaskTypeService;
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
import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.service.IOpwtTaskDetailService;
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
@RequestMapping("/opwt/opwtTaskDetail")
public class OpwtTaskDetailController extends BaseController
{
    private String prefix = "opwt/opwtTaskDetail";
	
	@Autowired
	private IOpwtTaskDetailService opwtTaskDetailService;
	
	@RequiresPermissions("opwt:opwtTaskDetail:view")
	@GetMapping()
	public String opwtTaskDetail()
	{
	    return prefix + "/opwtTaskDetail";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(OpwtTaskDetail opwtTaskDetail)
	{
		startPage();
        List<OpwtTaskDetail> list = opwtTaskDetailService.selectOpwtTaskDetailList(opwtTaskDetail);
		return getDataTable(list);
	}

	/**
	 * 导出列表
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(OpwtTaskDetail opwtTaskDetail)
    {
    	List<OpwtTaskDetail> list = opwtTaskDetailService.selectOpwtTaskDetailList(opwtTaskDetail);
        ExcelUtil<OpwtTaskDetail> util = new ExcelUtil<OpwtTaskDetail>(OpwtTaskDetail.class);
        return util.exportExcel(list, "opwtTaskDetail");
    }
	
	/**
	 * 新增
	 */
	@GetMapping("/add/{taskTypeId}")
	public String add(@PathVariable("taskTypeId") String taskTypeId, ModelMap mmap)
	{
		String userName = ShiroUtils.getSysUser().getUserName();
		mmap.put("taskTypeId", taskTypeId);
		mmap.put("userName", userName);
		return prefix + "/add";
	}
	
	/**
	 * 新增保存
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(OpwtTaskDetail opwtTaskDetail)
	{		
		return toAjax(opwtTaskDetailService.insertOpwtTaskDetail(opwtTaskDetail));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		OpwtTaskDetail opwtTaskDetail = opwtTaskDetailService.selectOpwtTaskDetailById(id);
		mmap.put("opwtTaskDetail", opwtTaskDetail);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(OpwtTaskDetail opwtTaskDetail)
	{
		return toAjax(opwtTaskDetailService.updateOpwtTaskDetail(opwtTaskDetail));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(opwtTaskDetailService.deleteOpwtTaskDetailByIds(ids));
	}

	/**
	 * 删除
	 */
	@RequiresPermissions("opwt:opwtTaskDetail:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping("/removeAll")
	@ResponseBody
	public AjaxResult removeAll(String ids) {
		return toAjax(opwtTaskDetailService.deleteOpwtTaskDetailByIds(ids));
	}
}