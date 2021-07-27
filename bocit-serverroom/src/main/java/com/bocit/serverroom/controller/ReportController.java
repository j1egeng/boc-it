package com.bocit.serverroom.controller;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.text.Convert;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.serverroom.domain.Visitor;
import com.bocit.serverroom.service.IVisitorService;
import com.bocit.system.domain.SysOperLog;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Controller
@RequestMapping("/serverroom/report")
public class ReportController extends BaseController
{
    private String prefix = "serverroom/report";
	
	@Autowired
	private IVisitorService visitorService;
	
	@RequiresPermissions("srac:report:view")
	@GetMapping()
	public String report()
	{
	    return prefix + "/report";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("srac:report:view")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(Visitor visitor, String phases)
	{
		startPage();
		logger.info("phases: " + phases);
		
		if(StringUtils.isNotBlank(phases)) {
			String[] phaseValues = Convert.toStrArray(phases);
			visitor.getParams().put("phaseValues", phaseValues);
		}
		
        List<Visitor> list = visitorService.selectVisitorList(visitor);
		return getDataTable(list);
	}
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("srac:report:view")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(Visitor visitor)
    {
    	List<Visitor> list = visitorService.selectVisitorList(visitor);
        ExcelUtil<Visitor> util = new ExcelUtil<Visitor>(Visitor.class);
        return util.exportExcel(list, "visitor");
    }
	
}