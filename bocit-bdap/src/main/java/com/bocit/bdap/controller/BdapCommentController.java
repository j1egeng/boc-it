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

import com.bocit.bdap.domain.BdapComment;
import com.bocit.bdap.service.IBdapCommentService;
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
@RequestMapping("/serverroom/bdapComment")
public class BdapCommentController extends BaseController
{
    private String prefix = "serverroom/bdapComment";
	
	@Autowired
	private IBdapCommentService bdapCommentService;
	
	@RequiresPermissions("serverroom:bdapComment:view")
	@GetMapping()
	public String bdapComment()
	{
	    return prefix + "/bdapComment";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("serverroom:bdapComment:list")
	@PostMapping("/list")
	@ResponseBody
	public TableDataInfo list(BdapComment bdapComment)
	{
		startPage();
        List<BdapComment> list = bdapCommentService.selectBdapCommentList(bdapComment);
		return getDataTable(list);
	}
	
	
	/**
	 * 导出列表
	 */
	@RequiresPermissions("serverroom:bdapComment:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapComment bdapComment)
    {
    	List<BdapComment> list = bdapCommentService.selectBdapCommentList(bdapComment);
        ExcelUtil<BdapComment> util = new ExcelUtil<BdapComment>(BdapComment.class);
        return util.exportExcel(list, "bdapComment");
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
	@RequiresPermissions("serverroom:bdapComment:add")
	@Log(title = "", businessType = BusinessType.INSERT)
	@PostMapping("/add")
	@ResponseBody
	public AjaxResult addSave(BdapComment bdapComment)
	{		
		return toAjax(bdapCommentService.insertBdapComment(bdapComment));
	}

	/**
	 * 修改
	 */
	@GetMapping("/edit/{id}")
	public String edit(@PathVariable("id") Integer id, ModelMap mmap)
	{
		BdapComment bdapComment = bdapCommentService.selectBdapCommentById(id);
		mmap.put("bdapComment", bdapComment);
	    return prefix + "/edit";
	}
	
	/**
	 * 修改保存
	 */
	@RequiresPermissions("serverroom:bdapComment:edit")
	@Log(title = "", businessType = BusinessType.UPDATE)
	@PostMapping("/edit")
	@ResponseBody
	public AjaxResult editSave(BdapComment bdapComment)
	{		
		return toAjax(bdapCommentService.updateBdapComment(bdapComment));
	}
	
	/**
	 * 删除
	 */
	@RequiresPermissions("serverroom:bdapComment:remove")
	@Log(title = "", businessType = BusinessType.DELETE)
	@PostMapping( "/remove")
	@ResponseBody
	public AjaxResult remove(String ids)
	{		
		return toAjax(bdapCommentService.deleteBdapCommentByIds(ids));
	}
	
}