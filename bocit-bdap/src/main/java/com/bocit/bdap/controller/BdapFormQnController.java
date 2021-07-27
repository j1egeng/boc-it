package com.bocit.bdap.controller;

import java.util.Date;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import com.bocit.bdap.domain.BdapFormQn;
import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.bdap.entity.vo.BdapFormSecNameVo;
import com.bocit.bdap.service.IBdapAppService;
import com.bocit.bdap.service.IBdapFormQnService;
import com.bocit.bdap.service.IBdapFormSecService;
import com.bocit.bdap.service.IBdapFormService;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.domain.SysDictType;
import com.bocit.system.service.ISysDictTypeService;

/**
 *  信息操作处理
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Controller
@RequestMapping("/bdap/bdapFormQn")
public class BdapFormQnController extends BaseController
{
    private String prefix = "bdap/bdapFormQn";
	
    @Autowired
	private IBdapFormService bdapFormService; 
	
	@Autowired
	private IBdapFormQnService bdapFormQnService;
	
	@Autowired
	private IBdapFormSecService bdapFormSecService;
	
	@Autowired
    private ISysDictTypeService dictTypeService;
	
	@Autowired
	private IBdapAppService bdapAppService;
	

	@GetMapping()
	public String bdapFormQn( ModelMap mmap)
	{
	    return prefix + "/bdapFormQn";
	}
	
	/**
	 * 查询列表
	 */
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(BdapFormQn bdapFormQn)
	{
		startPage();
        List<BdapFormQn> list = bdapFormQnService.selectBdapFormQnList(bdapFormQn);
		return getDataTable(list);
	}
	
	
	/**
	 * 动态显示表段列表
	 */
    @GetMapping("/listFormSec/{formId}")
    @ResponseBody
    public  List<BdapFormSecNameVo> listFormSec( @PathVariable("formId") Long formId) {
    	List<BdapFormSecNameVo> list = bdapFormSecService.listBdapFormSecName(formId); 
        return list;
    }
    
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("bdap:bdapFormQn:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapFormQn bdapFormQn)
    {
    	List<BdapFormQn> list = bdapFormQnService.selectBdapFormQnList(bdapFormQn);
        ExcelUtil<BdapFormQn> util = new ExcelUtil<BdapFormQn>(BdapFormQn.class);
        return util.exportExcel(list, "bdapFormQn");
    }
	
	/**
	 * 新增
	 */
	@GetMapping("/add")
	public String add(ModelMap mmap, SysDictType dictType)
	{
		mmap.put("formList", bdapFormService.listBdapFormName());
    	mmap.put("dictList", dictTypeService.selectDictTypeList(dictType));
	    return prefix + "/add";
	}
	
	/**
	 * 新增
	 */
	@GetMapping("/add/{formSecId}")
	public String add(ModelMap mmap, SysDictType dictType, @PathVariable("formSecId") Long formSecId)
	{
		BdapFormSec targetSec = bdapFormSecService.selectBdapFormSecById(formSecId);
    	mmap.put("parentFormSec", targetSec);
    	mmap.put("formSecList", bdapFormSecService.listBdapFormSecName(targetSec.getFormId()));
    	mmap.put("parentForm", bdapFormService.selectBdapFormById(targetSec.getFormId()));
		mmap.put("formList", bdapFormService.listBdapFormName());
    	mmap.put("dictList", dictTypeService.selectDictTypeList(dictType));
	    return prefix + "/add";
	}
	
	/**
	 * 新增保存
	 */
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(BdapFormQn bdapFormQn)
	{		
		System.out.println("FormQn: " + bdapFormQn);
		bdapFormQn.setVersion(1);
		bdapFormQn.setCreatedBy(ShiroUtils.getUserId());
		bdapFormQn.setCreatedTime(new Date());
		return toAjax(bdapFormQnService.insertBdapFormQn(bdapFormQn));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Long id, ModelMap mmap, SysDictType dictType)
	{
		BdapFormQn bdapFormQn = bdapFormQnService.selectBdapFormQnById(id);
		mmap.put("bdapFormQn", bdapFormQn);
		mmap.put("formList", bdapFormService.listBdapFormName());
		mmap.put("formSecList", bdapFormSecService.listBdapFormSecName(bdapFormQn.getFormId())); 
    	mmap.put("dictList", dictTypeService.selectDictTypeList(dictType));
    	bdapFormQn.setVersion(bdapFormQn.getVersion()+1);
		bdapFormQn.setUpdatedBy(ShiroUtils.getUserId());
		bdapFormQn.setUpdatedTime(new Date());
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("bdap:bdapFormQn:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(BdapFormQn bdapFormQn)
	{		
		return toAjax(bdapFormQnService.updateBdapFormQn(bdapFormQn));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("bdap:bdapFormQn:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(bdapFormQnService.deleteBdapFormQnByIds(ids));
	}
	
}