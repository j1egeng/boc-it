package com.bocit.opwt.controller;

import java.util.Date;
import java.util.List;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.opwt.domain.OpwtAppTask;
import com.bocit.opwt.domain.OpwtAppTaskList;
import com.bocit.opwt.entity.vo.OpwtAppTaskVo;
import com.bocit.opwt.service.IOpwtAppTaskService;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.util.ShiroUtils;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Controller
@RequestMapping("/opwt/opwtAppTask")
public class OpwtAppTaskController extends BaseController
{
    private String prefix = "opwt/opwtAppTask";
	
	@Autowired
	private IOpwtAppTaskService opwtAppTaskService;
	
	@RequiresPermissions("opwt:opwtAppTask:view")
	@GetMapping()
	public String opwtAppTask()
	{
	    return prefix + "/opwtAppTask";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("opwt:opwtAppTask:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(OpwtAppTask opwtAppTask)
	{
		startPage();
        List<OpwtAppTask> list = opwtAppTaskService.selectOpwtAppTaskList(opwtAppTask);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("opwt:opwtAppTask:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(OpwtAppTask opwtAppTask)
    {
    	List<OpwtAppTask> list = opwtAppTaskService.selectOpwtAppTaskList(opwtAppTask);
        ExcelUtil<OpwtAppTask> util = new ExcelUtil<OpwtAppTask>(OpwtAppTask.class);
        return util.exportExcel(list, "opwtAppTask");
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
	@RequiresPermissions("opwt:opwtAppTask:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(OpwtAppTask opwtAppTask)
	{		
		return toAjax(opwtAppTaskService.insertOpwtAppTask(opwtAppTask));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		OpwtAppTask opwtAppTask = opwtAppTaskService.selectOpwtAppTaskById(id);
		mmap.put("opwtAppTask", opwtAppTask);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存AppTask
	 */
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(Integer[] id, String[] doneBy, String[] checkedBy, String[] remark, Date[] doneTime, String[] inputValue1, String[] inputValue2, String[] inputValue3)
	{		

		for(int i = 0; i < id.length; i++) {
			OpwtAppTask opwtAppTask = opwtAppTaskService.selectOpwtAppTaskById(id[i]);
			opwtAppTask.setDoneBy(doneBy[i]);
			opwtAppTask.setCheckedBy(checkedBy[i]);
			opwtAppTask.setRemark(remark[i]);
			opwtAppTask.setDoneTime(doneTime[i]);
			opwtAppTask.setInputValue1(inputValue1[i]);
			opwtAppTask.setInputValue2(inputValue2[i]);
			opwtAppTask.setInputValue3(inputValue3[i]);
			opwtAppTask.setVersion(opwtAppTask.getVersion()+1);
			opwtAppTask.setUpdateBy(ShiroUtils.getSysUser().getUserName());
			opwtAppTask.setUpdatedTime(new Date());
			int result = opwtAppTaskService.updateOpwtAppTask(opwtAppTask);
            if (!AjaxResult.success().equals(toAjax(result))) {
                return toAjax(result);
            }
		}
		return AjaxResult.success();
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("opwt:opwtAppTask:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(opwtAppTaskService.deleteOpwtAppTaskByIds(ids));
	}
	
}