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

import com.bocit.bdap.domain.BdapAttachment;
import com.bocit.bdap.service.IBdapAttachmentService;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;

/**
 * 信息操作处理
 *
 * @author Yumin
 * @date 2021-04-23
 */
@Controller
@RequestMapping("/serverroom/bdapAttachment")
public class BdapAttachmentController extends BaseController {
    private String prefix = "serverroom/bdapAttachment";

    @Autowired
    private IBdapAttachmentService bdapAttachmentService;

    @RequiresPermissions("serverroom:bdapAttachment:view")
    @GetMapping()
    public String bdapAttachment() {
        return prefix + "/bdapAttachment";
    }

    /**
     * 查询列表
     */
    @RequiresPermissions("serverroom:bdapAttachment:list")
    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(BdapAttachment bdapAttachment) {
        startPage();
        List<BdapAttachment> list = bdapAttachmentService.selectBdapAttachmentList(bdapAttachment);
        return getDataTable(list);
    }


    /**
     * 导出列表
     */
    @RequiresPermissions("serverroom:bdapAttachment:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapAttachment bdapAttachment) {
        List<BdapAttachment> list = bdapAttachmentService.selectBdapAttachmentList(bdapAttachment);
        ExcelUtil<BdapAttachment> util = new ExcelUtil<BdapAttachment>(BdapAttachment.class);
        return util.exportExcel(list, "bdapAttachment");
    }

    /**
     * 新增
     */
    @GetMapping("/add")
    public String add() {
        return prefix + "/add";
    }

    /**
     * 新增保存
     */
    @RequiresPermissions("serverroom:bdapAttachment:add")
    @Log(title = "", businessType = BusinessType.INSERT)
    @PostMapping("/add")
    @ResponseBody
    public AjaxResult addSave(BdapAttachment bdapAttachment) {
        return toAjax(bdapAttachmentService.insertBdapAttachment(bdapAttachment));
    }

    /**
     * 修改
     */
    @GetMapping("/edit/{id}")
    public String edit(@PathVariable("id") Long id, ModelMap mmap) {
        BdapAttachment bdapAttachment = bdapAttachmentService.selectBdapAttachmentById(id);
        mmap.put("bdapAttachment", bdapAttachment);
        return prefix + "/edit";
    }

    /**
     * 修改保存
     */
    @RequiresPermissions("serverroom:bdapAttachment:edit")
    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/edit")
    @ResponseBody
    public AjaxResult editSave(BdapAttachment bdapAttachment) {
        return toAjax(bdapAttachmentService.updateBdapAttachment(bdapAttachment));
    }

    /**
     * 删除
     */
    @RequiresPermissions("serverroom:bdapAttachment:remove")
    @Log(title = "", businessType = BusinessType.DELETE)
    @PostMapping("/remove")
    @ResponseBody
    public AjaxResult remove(String ids) {
        return toAjax(bdapAttachmentService.deleteBdapAttachmentByIds(ids));
    }

}