package com.bocit.bdap.controller;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.bocit.bdap.domain.*;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.service.*;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.entity.vo.BdapFormRendererVo;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.core.domain.Ztree;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.framework.web.service.DictService;
import com.bocit.system.domain.SysDictData;
import com.bocit.system.domain.SysDictType;
import com.bocit.system.domain.SysRole;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysDictDataService;
import com.bocit.system.service.ISysDictTypeService;
import com.bocit.system.service.ISysUserService;

/**
 * 信息操作处理
 *
 * @author Yumin
 * @date 2021-04-23
 */
@Controller
@RequestMapping("/bdap/bdapForm")
public class BdapFormController extends BaseController {
    private String prefix = "bdap/bdapForm";

    @Autowired
    private IBdapFormService bdapFormService;

    @Autowired
    private IBdapFormSecService bdapFormSecService;

    @Autowired
    private IBdapFormQnService bdapFormQnService;

    @Autowired
    private IBdapFormQnAnsService bdapFormQnAnsService;

    @Autowired
    private ISysUserService userService;

    @Autowired
    private ISysDictDataService dictService;

    @Autowired
    private ISysDictTypeService dictTypeService;

    @Autowired
    private ApprovalAccess approvalAccess;

    @Autowired
    private UserRealm userRealm;

    @RequiresPermissions("bdap:bdapForm:view")
    @GetMapping()
    public String bdapForm() {
        return prefix + "/bdapForm";
    }

    /**
     * 查询列表
     */
    @GetMapping("/list")
    @ResponseBody
    public List<BdapForm> list(BdapForm bdapForm) {
        List<BdapForm> list = bdapFormService.selectBdapFormList(bdapForm);
        return list;
    }

    /**
     * 加载所有表单列表树
     */
    @GetMapping("/formTreeData")
    @ResponseBody
    public List<Ztree> formTreeData(SysRole role) {
        List<Ztree> ztrees = bdapFormService.formTreeData();
        return ztrees;
    }


    /**
     * 导出列表
     */
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapForm bdapForm) {
        List<BdapForm> list = bdapFormService.selectBdapFormList(bdapForm);
        ExcelUtil<BdapForm> util = new ExcelUtil<BdapForm>(BdapForm.class);
        return util.exportExcel(list, "bdapForm");
    }

    /**
     * 新增表单
     */
    @GetMapping("/add")
    public String add() {
        return prefix + "/add";
    }

    /**
     * 新增表段
     */
    @GetMapping("/addSec")
    public String addSec(Model model) {
        List<Map<Long, String>> forms = bdapFormService.listBdapFormName();
        model.addAttribute("forms", forms);
        return prefix + "/addSec";
    }

    /**
     * 新增表单保存
     */
    @Log(title = "", businessType = BusinessType.INSERT)
    @PostMapping("/add")
    @ResponseBody
    public AjaxResult addSave(BdapForm bdapForm) {
        bdapForm.setVersion((float) 1);
        bdapForm.setCreatedBy(ShiroUtils.getUserId());
        bdapForm.setCreatedTime(new Date());

        return toAjax(bdapFormService.insertBdapForm(bdapForm));
    }

    /**
     * 新增表段保存
     */
    @Log(title = "", businessType = BusinessType.INSERT)
    @PostMapping("/addSec")
    @ResponseBody
    public AjaxResult addSecSave(BdapFormSec bdapFormSec) {
        bdapFormSec.setVersion(1);
        bdapFormSec.setCreatedBy(ShiroUtils.getUserId());
        bdapFormSec.setCreatedTime(new Date());

        return toAjax(bdapFormSecService.insertBdapFormSec(bdapFormSec));
    }

    /**
     * 查询表段中的字段
     */
    @GetMapping("/listQn/{formSecId}")
    public String detail(@PathVariable("formSecId") Long formSecId, ModelMap mmap) {
        BdapFormSec targetSec = bdapFormSecService.selectBdapFormSecById(formSecId);
        mmap.put("formSec", targetSec);
        mmap.put("formSecList", bdapFormSecService.listBdapFormSecName(targetSec.getFormId()));
        mmap.put("form", bdapFormService.selectBdapFormById(targetSec.getFormId()));
        mmap.put("formList", bdapFormService.listBdapFormName());
        return "bdap/bdapFormQn/bdapFormQn";
    }

    /**
     * 修改表单
     */
    @GetMapping("/edit/{id}")
    public String edit(@PathVariable("id") Long id, ModelMap mmap) {
        BdapForm bdapForm = bdapFormService.selectBdapFormById(id);
        mmap.put("bdapForm", bdapForm);
        bdapForm.setVersion(bdapForm.getVersion() + 1);
        bdapForm.setUpdatedBy(ShiroUtils.getUserId());
        bdapForm.setUpdatedTime(new Date());
        return prefix + "/edit";
    }

    /**
     * 修改表段
     */
    @GetMapping("/editSec/{id}")
    public String editSec(@PathVariable("id") Long id, ModelMap mmap) {
        BdapFormSec bdapFormSec = bdapFormSecService.selectBdapFormSecById(id);
        List<Map<Long, String>> forms = bdapFormService.listBdapFormName();
        mmap.put("bdapFormSec", bdapFormSec);
        mmap.put("formList", forms);
        bdapFormSec.setVersion(bdapFormSec.getVersion() + 1);
        bdapFormSec.setUpdatedBy(ShiroUtils.getUserId());
        bdapFormSec.setUpdatedTime(new Date());
        return prefix + "/editSec";
    }

    /**
     * 修改保存表单
     */
    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/edit")
    @ResponseBody
    public AjaxResult editSave(BdapForm bdapForm) {
        return toAjax(bdapFormService.updateBdapForm(bdapForm));
    }

    /**
     * 修改保存表段
     */
    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/editSec")
    @ResponseBody
    public AjaxResult editSaveSec(BdapFormSec bdapFormSec) {
        return toAjax(bdapFormSecService.updateBdapFormSec(bdapFormSec));
    }

    /**
     * 表单预览
     */
    @GetMapping("/getform/{formId}")
    public String getForm(@PathVariable("formId") Long formId, ModelMap mmap) {
        mmap.put("formId", formId);
        return prefix + "/preview";
    }

    /**
     * 表单预览
     */
    @GetMapping("/preview/{formId}")
    public String preview(@PathVariable("formId") Long formId, ModelMap mmap) {
        mmap.put("formId", formId);
        return prefix + "/previewBox";
    }

    /**
     * 表单预览request data
     */
    @GetMapping("/render/{formId}")
    @ResponseBody
    public BdapFormRendererVo render(@PathVariable("formId") Long formId, ModelMap mmap) {
        BdapFormRendererVo formRenderer = new BdapFormRendererVo();
        BdapForm form = bdapFormService.selectBdapFormById(formId);
        List<BdapFormSec> formSecs = bdapFormSecService.listBdapFormSecByFormId(formId);
        List<BdapFormQn> formQns = bdapFormQnService.listBdapFormQnByFormId(formId);
        Map<Long, List<SysDictData>> formQnDictList = new HashMap<>();
        for (BdapFormQn qn : formQns) {
            if (qn.getOptions() != null) {
                formQnDictList.put(qn.getId(), dictService.selectDictDataByType(qn.getOptions()));
                mmap.put("qn" + qn.getId() + "Options", dictTypeService.selectDictTypeByType(qn.getOptions()));
            }
        }
        formRenderer.setId(formId);
        formRenderer.setName(form.getName());
        formRenderer.setDescription(form.getDescription());
        formRenderer.setBdapformSec(formSecs);
        formRenderer.setBdapformQn(formQns);
        formRenderer.setFormQnDictList(formQnDictList);
        return formRenderer;
    }

    /**
     * 申请表单data
     */
    @GetMapping("/render-app-form/{formId}")
    @ResponseBody
    public BdapFormRendererVo renderAppForm(@PathVariable("formId") Long formId, ModelMap mmap) {
        BdapFormRendererVo formRenderer = new BdapFormRendererVo();
        BdapForm form = bdapFormService.selectBdapFormById(formId);
        List<BdapFormSec> formSecs = new ArrayList<>();
        //get the section for application(the 1st section by default)
        formSecs.add(bdapFormSecService.listBdapFormSecByFormId(formId).get(0));
        List<BdapFormQn> formQns = bdapFormQnService.listBdapFormQnByFormId(formId);
        Map<Long, List<SysDictData>> formQnDictList = new HashMap<>();
        for (BdapFormQn qn : formQns) {
            if (qn.getOptions() != null) {
                formQnDictList.put(qn.getId(), dictService.selectDictDataByType(qn.getOptions()));
                mmap.put("qn" + qn.getId() + "Options", dictTypeService.selectDictTypeByType(qn.getOptions()));
            }
        }
        formRenderer.setId(formId);
        formRenderer.setName(form.getName());
        formRenderer.setDescription(form.getDescription());
        formRenderer.setBdapformSec(formSecs);
        formRenderer.setBdapformQn(formQns);
        formRenderer.setFormQnDictList(formQnDictList);
        return formRenderer;
    }

    /**
     * 表单审核section data
     */
    @GetMapping("/render-check-form/{formId}/{appId}")
    @ResponseBody
    public BdapFormRendererVo renderCheckForm(@PathVariable("formId") Long formId, @PathVariable("appId") Integer appId, ModelMap mmap) {
        BdapApp app = approvalAccess.readable(appId);
        if (!approvalAccess.owns(app, approvalAccess.actor()))
            throw new com.bocit.common.exception.BusinessException("请先领取当前任务");
        String task = app.getTask();
        BdapFormRendererVo formRenderer = new BdapFormRendererVo();
        BdapForm form = bdapFormService.selectBdapFormById(formId);
        List<BdapFormSec> formSecs = bdapFormSecService.listBdapFormSecByFormId(formId);
        List<BdapFormSec> formSecsFiltered = new ArrayList<BdapFormSec>();
        for (BdapFormSec sec : formSecs) {
            if (sec.getPerms() == null) {
                continue;
            }
            String[] perms = sec.getPerms().split(":");
            String permsRole = perms[0];
            String permsDept = perms[1];
            String permsTask = perms[2];
            Boolean permsReassignable = false;
            if (perms.length == 4 && (AppConstants.REASSIGN).equals(perms[3])) {
                permsReassignable = true;
            }
            String assignGroup = app.getAssignGroup();
            String assignee = app.getAssignee();
            SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
            Set<String> roles = userRealm.geAuthorizationInfo(SecurityUtils.getSubject().getPrincipals());
            for (String role : roles) {
                if (role.equals(permsRole) && (permsDept.equals(assignGroup) || permsDept.equals("all")) && permsTask.equals(task)
                        && user.getDept().getDeptName().equals(assignGroup) && assignee.equals(role)) {
                    if ((permsReassignable && app.getContactedWith().equals(user.getUserName())) || !permsReassignable) {
                        formSecsFiltered.add(sec);
                    }
                }
            }
        }
        List<BdapFormQn> formQns = bdapFormQnService.listBdapFormQnByFormId(formId);
        Map<Long, List<SysDictData>> formQnDictList = new HashMap<>();
        for (BdapFormQn qn : formQns) {
            if (qn.getOptions() != null) {
                formQnDictList.put(qn.getId(), dictService.selectDictDataByType(qn.getOptions()));
                mmap.put("qn" + qn.getId() + "Options", dictTypeService.selectDictTypeByType(qn.getOptions()));
            }
        }
        formRenderer.setId(formId);
        formRenderer.setName(form.getName());
        formRenderer.setBdapformSec(formSecsFiltered);
        formRenderer.setBdapformQn(formQns);
        formRenderer.setFormQnDictList(formQnDictList);
        return formRenderer;
    }


    @PostMapping("/upload")
    public @ResponseBody
    AjaxResult doUpload(@RequestPart("file") MultipartFile multipartFile) {
        String message = "Uploaded: " + multipartFile.getSize() + " bytes";
        return AjaxResult.success(message);
    }


    /**
     * 删除
     */
    @RequiresPermissions("bdap:bdapWorkflow:remove")
    @Log(title = "", businessType = BusinessType.DELETE)
    @RequestMapping("/remove/{id}")
    @ResponseBody
    public AjaxResult remove(@PathVariable(value = "id") String id) throws URISyntaxException {
        String[] split = id.split("[.]");
        long newId = Long.parseLong(split[0]);
        if (AppConstants.FORM.equals(split[1])) {
            List<BdapFormSec> bdapFormSecs = bdapFormSecService.selectBdapFormSecByFormId(newId);
            if (bdapFormSecs.size() == 0) {
                bdapFormService.deleteBdapFormByIds(newId + "");
                return new AjaxResult(AjaxResult.Type.SUCCESS, "Successful");
            } else {
                return new AjaxResult(AjaxResult.Type.ERROR, "The form contains several sections");
            }
        } else {
            List<BdapFormQn> bdapFormQn = bdapFormQnService.selectBdapFormQnBySecId(newId);
            for (BdapFormQn formQn : bdapFormQn) {
                List<BdapFormQnAns> bdapFormQnAns = bdapFormQnAnsService.selectBdapFormQnAnsByQnId(formQn.getId());
                if (bdapFormQnAns.size() != 0) {
                    return new AjaxResult(AjaxResult.Type.ERROR, "The section are using");

                }
            }

            for (BdapFormQn formQn : bdapFormQn) {
                bdapFormQnService.deleteBdapFormQnByIds(formQn.getId() + "");
            }
            bdapFormSecService.deleteBdapFormSecByIds(newId + "");
            return new AjaxResult(AjaxResult.Type.SUCCESS, "Successful");
        }

    }
}