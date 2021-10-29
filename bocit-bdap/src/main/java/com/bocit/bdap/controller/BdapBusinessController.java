package com.bocit.bdap.controller;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import com.bocit.bdap.constants.BizConstants;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.domain.BdapForm;
import com.bocit.bdap.domain.BdapWorkflow;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.bdap.service.IBdapAppService;
import com.bocit.bdap.service.IBdapFormService;
import com.bocit.bdap.service.IBdapWorkflowService;

import com.bocit.system.service.ISysUserService;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import com.bocit.bdap.domain.BdapBusiness;
import com.bocit.bdap.service.IBdapBusinessService;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.system.domain.SysUser;

import javax.xml.crypto.Data;

/**
 * 信息操作处理
 *
 * @author Yumin
 * @date 2021-04-23
 */
@Controller
@RequestMapping("/bdap/bdapBusiness")
public class BdapBusinessController extends BaseController {
    private String prefix = "bdap/bdapBusiness";

    @Autowired
    private IBdapBusinessService bdapBusinessService;

    @Autowired
    private IBdapFormService bdapFormService;

    @Autowired
    private ISysUserService userService;

    @Autowired
    private IBdapWorkflowService bdapWorkflowService;

    @Autowired
    private IBdapAppService bdapAppService;

    @RequiresPermissions("bdap:bdapBusiness:view")
    @GetMapping()
    public String bdapBusiness() {
        return prefix + "/bdapBusiness";
    }

    /**
     * 查询列表
     */
    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(BdapBusiness bdapBusiness) {
        startPage();
        List<BdapBusiness> list = bdapBusinessService.selectBdapBusinessList(bdapBusiness);
        return getDataTable(list);
    }


    /**
     * 导出列表
     */
    @RequiresPermissions("bdap:bdapBusiness:export")
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapBusiness bdapBusiness) {
        List<BdapBusiness> list = bdapBusinessService.selectBdapBusinessList(bdapBusiness);
        ExcelUtil<BdapBusiness> util = new ExcelUtil<BdapBusiness>(BdapBusiness.class);
        return util.exportExcel(list, "bdapBusiness");
    }

    /**
     * 新增
     */
    @GetMapping("/add")
    public String add(ModelMap map) {
        List<BdapForm> bdapForms = bdapFormService.selectBdapFormAll();
        map.put("forms", bdapForms);
        BdapWorkflow bdapWorkflow = new BdapWorkflow();
        List<BdapWorkflow> bdap = bdapWorkflowService.selectBdapWorkflowList(bdapWorkflow);
        //filter out valid workflow only
        List<BdapWorkflow> validWorkflows = bdap.stream().filter(u -> u.getStatus().equals("valid")).collect(Collectors.toList());
        map.put("workflows", validWorkflows);
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        map.put("user", user);
        return prefix + "/add";
    }

    /**
     * 新增保存
     */
    @Log(title = "", businessType = BusinessType.INSERT)
    @PostMapping("/add")
    @ResponseBody
    public AjaxResult addSave(BdapBusiness bdapBusiness) {
        bdapBusiness.setVersion(1);
        bdapBusiness.setCreatedTime(new Date());
        return toAjax(bdapBusinessService.insertBdapBusiness(bdapBusiness));
    }

    /**
     * 修改
     */
    @GetMapping("/edit/{id}")
    public String edit(@PathVariable("id") Integer id, ModelMap map) {
        BdapBusiness bdapBusiness = bdapBusinessService.selectBdapBusinessById(id);
        Long formId = bdapBusiness.getFormId();
        String wfModelId = bdapBusiness.getWfModelId();
        map.put("bdapBusiness", bdapBusiness);
        List<BdapForm> bdapForms = bdapFormService.selectBdapFormAll();
        for (BdapForm bdapForm : bdapForms) {
            if (formId.equals(bdapForm.getId())) {
                map.put("formName", bdapForm.getName());
            }
        }
        map.put("forms", bdapForms);
        BdapWorkflow bdapWorkflow=new BdapWorkflow();
        List<BdapWorkflow> bdap = bdapWorkflowService.selectBdapWorkflowList(bdapWorkflow);
        //filter out valid workflow only
        List<BdapWorkflow> validWorkflows = bdap.stream().filter(u -> u.getStatus().equals("valid")).collect(Collectors.toList());
        map.put("workflows", validWorkflows);
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        map.put("user", user);
        return prefix + "/edit";
    }

    /**
     * 修改保存
     */
    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/edit")
    @ResponseBody
    public AjaxResult editSave(BdapBusiness bdapBusiness) {
        BdapBusiness business = bdapBusinessService.selectBdapBusinessById(bdapBusiness.getId());
        bdapBusiness.setVersion(business.getVersion() + 1);
        bdapBusiness.setUpdatedTime(new Date());
        return toAjax(bdapBusinessService.updateBdapBusiness(bdapBusiness));
    }

    /**
     * 删除
     */
    @Log(title = "", businessType = BusinessType.DELETE)
    @PostMapping("/removeAll")
    @ResponseBody
    public AjaxResult remove(String ids) {
        return toAjax(bdapBusinessService.deleteBdapBusinessByIds(ids));
    }

    @Log(title = "", businessType = BusinessType.DELETE)
    @PostMapping("/remove/{id}")
    @ResponseBody
    public AjaxResult remove(@PathVariable(value = "id") Integer id) {
        List<BdapApp> bdapApps = bdapAppService.selectBdapAppByBizId(id);
        if (bdapApps.size() == 0) {
            return toAjax(bdapBusinessService.deleteBdapBusinessById(id));
        } else {
            return new AjaxResult(AjaxResult.Type.ERROR, BizConstants.ERROR_MSG);
        }

    }


    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Integer id, ModelMap map) {
        BdapBusiness bdapBusiness = bdapBusinessService.selectBdapBusinessById(id);
        BdapWorkflow bdapWorkflow = bdapWorkflowService.selectBdapWorkflowByDeployId(bdapBusiness.getWfModelId());
        SysUser sysUser = userService.selectUserById(bdapBusiness.getCreatedBy());
        map.put("biz", bdapBusiness);
        map.put("department", sysUser.getDept().getDeptName());
        map.put("formId", bdapBusiness.getFormId());
        map.put("workflowId", bdapWorkflow.getId());
        return prefix + "/detail";
    }

}