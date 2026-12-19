package com.bocit.bdap.controller;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.util.*;
import java.util.Map.Entry;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.Part;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.domain.*;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.bdap.entity.vo.BdapCommentVo;
import com.bocit.bdap.entity.vo.BdapFormQnAnsVo;
import com.bocit.bdap.service.*;
import com.bocit.bdap.util.DateConventionUtil;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.system.domain.SysRole;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysRoleService;
import com.sun.jna.platform.win32.Netapi32Util;

import ch.qos.logback.core.spi.FilterAttachable;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.bocit.bdap.App;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import com.bocit.bdap.service.IBdapAppService;
import com.bocit.bdap.service.IBdapAttachmentService;
import com.bocit.bdap.service.IBdapBusinessService;
import com.bocit.bdap.service.IBdapFormQnAnsService;
import com.bocit.common.annotation.Log;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.service.ISysUserService;

/**
 * 信息操作处理
 *
 * @author Yumin
 * @date 2021-04-23
 */
@Controller
@RequestMapping("/bdap/bdapApp")
public class BdapAppController extends BaseController {
    private String prefix = "bdap/bdapApp";

    @Autowired
    private IBdapAppService bdapAppService;

    @Autowired
    private ISysUserService userService;

    @Autowired
    private IBdapWorkflowService workflowService;

    @Autowired
    private IBdapSysDeptService deptService;

    @Autowired
    private ISysRoleService roleService;

    @Autowired
    private IBdapBusinessService bdapBusinessService;

    @Autowired
    private IBdapFormService bdapFormService;
    
    @Autowired
    private IBdapFormQnAnsService bdapFormQnAnsService;

    @Autowired
    private IBdapAttachmentService bdapAttachmentService;

    @Autowired
    private UserRealm userRealm;

    @Autowired
    private IBdapCommentService bdapCommentService;

    @RequiresPermissions("bdap:bdapApp:view")
    @GetMapping()
    public String bdapApp(ModelMap mmap) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();

        mmap.put("userName", user.getUserName());

        return prefix + "/bdapApp";
    }

    /**
     * 查询列表
     */

    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(BdapApp bdapApp) {
        Long deptId = userService.getDeptIdByUserId(ShiroUtils.getUserId());
        startPage();
        bdapApp.setSubmittedDep(deptId);
        //我的申请：只列出当前用户提交的申请
        bdapApp.setAppCreatedBy(ShiroUtils.getUserId());
        List<BdapApp> list = bdapAppService.selectBdapAppList(bdapApp);
        return getDataTable(list);
    }

    @RequiresPermissions("bdap:bdapApp:view")
    @GetMapping("/pending")
    public String pending() {
        return prefix + "/pending";
    }


    @RequestMapping("/listPending")
    @ResponseBody
    public TableDataInfo listPending(BdapApp bdapApp, String bizName) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        startPage();
        bdapApp.setAssignGroup(user.getDept().getDeptName());
        List<BdapApp> bdapApps = bdapAppService.listAppByAssignee(bdapApp);
        //过滤掉由自己创建的App，不可以又是创建人又是处理人
        List<BdapApp> bdapAppList = bdapApps.stream().filter(u -> !u.getAppCreatedBy().equals(user.getUserId())).collect(Collectors.toList());
        return getDataTable(bdapAppList);
    }

    @RequiresPermissions("bdap:bdapApp:view")
    @GetMapping("/processing")
    public String processing(ModelMap mmap) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        List<SysRole> roles = user.getRoles();
        Boolean reAssignFlag = false;
        for (SysRole role : roles) {
            if ("developer".equals(role.getRoleKey())) {
                reAssignFlag = true;
                break;
            }
        }
        if (user.getDeptId() != 101L) {
            reAssignFlag = false;
        }
        mmap.put("userName", user.getUserName());
        mmap.put("reAssignFlag", reAssignFlag);
        return prefix + "/processing";
    }


    @RequestMapping("/listProcessing")
    @ResponseBody
    public TableDataInfo listProcessing(BdapApp bdapApp, String bizName) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        startPage();
        bdapApp.setAssignGroup(user.getDept().getDeptName());
        List<BdapApp> bdapApps = bdapAppService.listAppByOwner(bdapApp);
        return getDataTable(bdapApps);
    }


    @RequiresPermissions("bdap:bdapApp:view")
    @GetMapping("/processed")
    public String processed() {
        return prefix + "/processed";
    }


    @RequestMapping("/listProcessed")
    @ResponseBody
    public TableDataInfo listProcessed(BdapApp bdapApp, String bizName) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        bdapApp.setAssignGroup(user.getDept().getDeptName());
        startPage();
        List<BdapApp> apps = bdapAppService.listProcessedApp(bdapApp);
        for (BdapApp app : apps) {
            SysUser checker = userService.selectUserById((Long) app.getParams().get("checker"));
            Map<String, Object> params = app.getParams();
            params.put("checker",checker.getUserName());
            app.setParams(params);
        }
        return getDataTable(apps);
    }


    @GetMapping("/release/{id}")
    @ResponseBody
    public AjaxResult release(@PathVariable("id") Integer id, ModelMap mmap) {
        BdapApp bdapApp = bdapAppService.selectBdapAppById(id);
        bdapApp.setOwner(null);
        bdapAppService.updateBdapApp(bdapApp);
        return new AjaxResult(AjaxResult.Type.SUCCESS, "Successful");
    }
    
    /**
     * 进入处理
     */
    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Integer appId, ModelMap mmap) {
        BdapApp bdapApp = bdapAppService.selectBdapAppById(appId);
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        String userName = user.getUserName();
        //设置owner
        bdapApp.setOwner(userName);
        bdapAppService.updateBdapApp(bdapApp);

        mmap.put("appId", appId);
        mmap.put("appStatus", bdapApp.getStatus());
        mmap.put("appTask", bdapApp.getTask());
        mmap.put("refNo", bdapApp.getRefNo());
        //Long formId = bdapBusinessService.selectBdapBusinessById(bdapAppService.selectBdapAppById(appId).getBizId()).getFormId();
        BdapBusiness bdapBusiness = bdapBusinessService.selectBdapBusinessById(bdapAppService.selectBdapAppById(appId).getBizId());
        mmap.put("formId", bdapBusiness.getFormId());
        mmap.put("bizName", bdapBusiness.getBizName());
        List<BdapFormQnAnsVo> formQnAnsList = bdapFormQnAnsService.listFormQnAnsByAppId(appId);
        mmap.put("formQnAnsList", formQnAnsList);
        if (bdapApp.getAssignGroup() != null && bdapApp.getAssignee() != null) {
            mmap.put("assigneeLabel", bdapApp.getAssignGroup() + "\u003A" + bdapApp.getAssignee());
        } else {
            mmap.put("assigneeLabel", userService.selectUserById(bdapApp.getAppCreatedBy()).getUserName());
        }
        return prefix + "/detailview";

    }
    
    /**
     * 处理申请，提交审核表
     */
    @PostMapping("/submit-check-form/{appId}/{formId}/{action}")
    @ResponseBody
    public AjaxResult submitCheckForm(HttpServletRequest request, @PathVariable("appId") Integer appId, @PathVariable("formId") Long formId, @PathVariable("action") Integer action) throws URISyntaxException {
        Long userId = ShiroUtils.getUserId();
        BdapComment bdapComment = new BdapComment();
        bdapComment.setAppId(appId);
        bdapComment.setVersion(1);
        bdapComment.setCreatedBy(userId);
        bdapComment.setCreatedTime(new Date());
        if(AppActionType.RETURN_INDEX.getCode().equals(action+"")) {
            bdapComment.setActionEvent(AppConstants.OPERATE);
        }else{
            bdapComment.setActionEvent(AppConstants.CHECK);
        }
        bdapComment.setActionType(action + "");
        BdapApp bdapApp = bdapAppService.selectBdapAppById(appId);
        String executionId = bdapApp.getExecutionId();
        WorkflowInfoDto workflowInfoDto = new WorkflowInfoDto();
        workflowInfoDto.setExecutionId(executionId);
        if(AppActionType.FINISH_INDEX.getCode().equals(action+"")){
            //change action to 2 to make workflow participant.setCheck(true) -> EndEvent config
            action = 2;
        }
        workflowInfoDto.setCheck(action + "");
        workflowService.completeTask(workflowInfoDto);
        WorkflowInfoDto workflowInfo = workflowService.searchInstanceStatus(workflowInfoDto);
        bdapComment.setAssignee(bdapApp.getAssignee());
        bdapComment.setAssignGroup(bdapApp.getAssignGroup());
        if (workflowInfo.isCompleted()) {
            bdapApp.setStatus(AppStatus.COMPLETE_INDEX.getCode());
            bdapApp.setFinishedTime(new Date());
            bdapApp.setAppUpdatedTime(new Date());
            bdapApp.setFinishedDep(bdapApp.getAssignGroup());
            bdapApp.setAssignee(null);
            bdapApp.setAssignGroup(null);
            bdapApp.setOwner(null);
            bdapApp.setTask(null);
            bdapAppService.updateBdapApp(bdapApp);
        } else {
            if (AppActionType.REJECT_INDEX.getCode().equals(action + "") && !"review".equals(workflowInfo.getStatus())) {
                bdapApp.setStatus(AppStatus.RESET_INDEX.getCode());
            } else if (AppActionType.RETURN_INDEX.getCode().equals(action + "")) {
                bdapApp.setStatus(AppStatus.RETURN_INDEX.getCode());
            } else {
                bdapApp.setStatus(AppStatus.PROCESSING_INDEX.getCode());
            }
            String assignee = workflowInfo.getAssignee();
            String assignGroup = workflowInfo.getAssignGroup();
            bdapApp.setAssignee(assignee);
            bdapApp.setAssignGroup(assignGroup);
            bdapApp.setAppUpdatedTime(new Date());
            bdapApp.setTask(workflowInfo.getTask());
            if (!"".equals(bdapApp.getContactedWith()) && AppConstants.DEVELOPER.equals(assignee) && AppConstants.ITD.equals(assignGroup)) {
                bdapApp.setOwner(bdapApp.getContactedWith());
            } else {
                bdapApp.setOwner(null);
                bdapApp.setContactedWith(null);
            }
            bdapAppService.updateBdapApp(bdapApp);
        }
        Map<String, String[]> formData = request.getParameterMap();
        for (Entry<String, String[]> entry : formData.entrySet()) {
            String qnId = entry.getKey();
            Long formQnId = Long.parseLong(qnId);
            //save new formQnAns
            BdapFormQnAns formQnAns = new BdapFormQnAns();
            String qnAns = entry.getValue()[0];
            bdapComment.setRemarks(qnAns);
            formQnAns.setAnsValue(qnAns);
            formQnAns.setFormId(formId);
            formQnAns.setFormQnId(formQnId);
            formQnAns.setVersion(1);
            formQnAns.setAppId(appId);
            formQnAns.setCreatedBy(userId);
            formQnAns.setCreatedTime(new Date());
            int result = bdapFormQnAnsService.insertBdapFormQnAns(formQnAns);
            if (!AjaxResult.success().equals(toAjax(result))) {
                return toAjax(result);
            }
        }
        bdapCommentService.insertBdapComment(bdapComment);

        return AjaxResult.success();
    }


    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/processAll")
    @ResponseBody
    public AjaxResult processAll(String ids, String actionStatus) {
        AjaxResult ajaxResult = bdapAppService.processAppByIds(ids, actionStatus);
        return ajaxResult;
    }

    /**
     * 申请状态count
     */
    @PostMapping("/count")
    @ResponseBody
    public Map<String, Integer> count(BdapApp bdapApp) {
        HashMap<String, Integer> map = new HashMap<>();
        Long deptId = userService.getDeptIdByUserId(ShiroUtils.getUserId());
        int processingCount = bdapAppService.countAppByDeptStatus(deptId, AppStatus.PROCESSING_INDEX.getCode());
        int returnCount = bdapAppService.countAppByDeptStatus(deptId, AppStatus.RESET_INDEX.getCode());
        int completedCount = bdapAppService.countAppByDeptStatus(deptId, AppStatus.COMPLETE_INDEX.getCode());
        int closedCount = bdapAppService.countAppByDeptStatus(deptId, AppStatus.CLOSE_INDEX.getCode());
        map.put("processingCount", processingCount);
        map.put("returnCount", returnCount);
        map.put("completedCount", completedCount);
        map.put("closedCount", closedCount);
        return map;
    }


    /**
     * 新建申请
     */
    @GetMapping("/add/{bizId}")
    public String add(@PathVariable("bizId") Integer bizId, ModelMap mmap) {
        BdapBusiness biz = bdapBusinessService.selectBdapBusinessById(bizId);
        BdapForm form = bdapFormService.selectBdapFormById(biz.getFormId());
        mmap.put("formId", form.getId());
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        mmap.put("username", user.getUserName());
        mmap.put("userDept", user.getDept().getDeptName());
        mmap.put("script", form.getJavascript());
        mmap.put("contactedWithUserList", userService.listUserByDeptNameAndRoleKey(AppConstants.ITD, AppConstants.DEVELOPER));
        return prefix + "/add";
    }
    
    /**
     * 选择业务
     */
    @GetMapping("/select-biz")
    public String selectBiz(ModelMap mmap) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        List<BdapBusiness> list = bdapBusinessService.selectBdapBusinessList(new BdapBusiness());
        mmap.put("bizList", list);
        return prefix + "/selectBiz";
    }
    
    /**
     * 显示业务集合
     */
    @GetMapping("/show-biz/{bizId}")
    @ResponseBody
    public BdapBusiness showBiz(@PathVariable("bizId") Integer bizId, ModelMap mmap) {
        mmap.put("bizId", bizId);
        return bdapBusinessService.selectBdapBusinessById(bizId);
    }
    
    /**
     * 保密协议
     */
    @GetMapping("/decl/{bizId}")
    public String decl(@PathVariable("bizId") Integer bizId, ModelMap mmap) {
        mmap.put("bizId", bizId);
        BdapBusiness bdapBusiness = bdapBusinessService.selectBdapBusinessById(bizId);
        if(bdapBusiness.isDeclDisable()) {
            return "redirect:/bdap/bdapApp/add/"+bizId;
        }else {
            return prefix + "/decl";
        }
    }
    
    /**
     * 快速查看
     */
    @GetMapping("/quick-view/{appId}")
    public String quickView(@PathVariable("appId") Integer appId, ModelMap mmap) {
        mmap.put("appId", appId);
        BdapApp app = bdapAppService.selectBdapAppById(appId);
        mmap.put("refNo", app.getRefNo());
        List<BdapFormQnAnsVo> formQnAnsList = bdapFormQnAnsService.listFormQnAnsByAppId(appId);
        mmap.put("formQnAnsList", formQnAnsList);
        mmap.put("contactedWith", app.getContactedWith());
        return prefix + "/quickview";
    }
    
    /**
     * 申请详情
     */
    @GetMapping("/detail-view/{appId}")
    public String detailView(@PathVariable("appId") Integer appId, ModelMap mmap) {
        BdapApp bdapApp = bdapAppService.selectBdapAppById(appId);
        mmap.put("appId", appId);
        mmap.put("appStatus", bdapApp.getStatus());
        mmap.put("appTask", bdapApp.getTask());
        mmap.put("refNo", bdapApp.getRefNo());
        Long formId = bdapBusinessService.selectBdapBusinessById(bdapAppService.selectBdapAppById(appId).getBizId()).getFormId();
        mmap.put("formId", formId);
        List<BdapFormQnAnsVo> formQnAnsList = bdapFormQnAnsService.listFormQnAnsByAppId(appId);
        mmap.put("formQnAnsList", formQnAnsList);
        if (bdapApp.getAssignGroup() != null && bdapApp.getAssignee() != null) {
            mmap.put("assigneeLabel", bdapApp.getAssignGroup() + "\u003A" + bdapApp.getAssignee());
        } else {
            mmap.put("assigneeLabel", userService.selectUserById(bdapApp.getAppCreatedBy()).getUserName());
        }
        return prefix + "/detailview";
    }
    
    /**
     * 查看进度
     */
    @GetMapping("/check-progress/{appId}")
    public String checkProgress(@PathVariable("appId") Integer appId, ModelMap mmap) {
        mmap.put("appId", appId);
        mmap.put("executionId", bdapAppService.selectBdapAppById(appId).getExecutionId());
        return prefix + "/checkProgress";
    }
    
    /**
     * 选择经办人
     */
    @GetMapping("/reassign/{appId}")
    public String reAssign(@PathVariable("appId") Integer appId, ModelMap mmap) {
        mmap.put("appId", appId);
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        BdapApp app = bdapAppService.selectBdapAppById(appId);
        SysRole sysRole = roleService.selectRoleByRoleKey(app.getAssignee());
        mmap.put("contactedWithUserList", userService.listUserByDeptIdAndRoleId(user.getDeptId(), sysRole.getRoleId()));
        return prefix + "/reassign";
    }

    @PostMapping("/reassign")
    @ResponseBody
    public AjaxResult reAssignSave(Integer appId, String contactedWith) {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        BdapApp app = bdapAppService.selectBdapAppById(appId);
        app.setOwner(contactedWith);
        app.setContactedWith(contactedWith);
        bdapAppService.updateBdapApp(app);
        BdapComment bdapComment = new BdapComment();
        bdapComment.setAppId(appId);
        bdapComment.setVersion(1);
        bdapComment.setCreatedBy(user.getUserId());
		bdapComment.setRemarks(contactedWith);
        bdapComment.setCreatedTime(new Date());
        bdapComment.setActionEvent(AppConstants.REASSIGN);
        bdapComment.setActionType(AppActionType.REASSIGN_INDEX.getCode());
        bdapComment.setAssignee(app.getAssignee());
        bdapComment.setAssignGroup(app.getAssignGroup());
        bdapCommentService.insertBdapComment(bdapComment);
        return AjaxResult.success();
    }
    
    /**
     * 新增保存申请
     */
    @Log(title = "", businessType = BusinessType.INSERT)
    @PostMapping("/add")
    @ResponseBody
    public int addSave(BdapApp bdapApp) throws URISyntaxException {
        BdapBusiness bdapBusiness = bdapBusinessService.selectBdapBusinessById(bdapApp.getBizId());
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        bdapApp.setWorkflowId(bdapBusiness.getWfModelId());
        WorkflowInfoDto workflowInfoDto = new WorkflowInfoDto();
        workflowInfoDto.setAssignee(user.getUserName());
        workflowInfoDto.setDeploymentId(bdapApp.getWorkflowId());
        WorkflowInfoDto workflow = workflowService.startWorkflow(workflowInfoDto);
        bdapApp.setRefNo(bdapAppService.getRefNo());
        bdapApp.setAssigneeId(user.getUserId());
        bdapApp.setStatus(AppStatus.PROCESSING_INDEX.getCode());
        bdapApp.setSubmittedTime(new Date());
        bdapApp.setSubmittedDep(user.getDeptId());
        bdapApp.setAppCreatedTime(new Date());
        bdapApp.setVersion(1);
        bdapApp.setBizId(bdapBusiness.getId());
        bdapApp.setExecutionId(workflow.getProcessInstanceId());
        bdapApp.setAppCreatedBy(user.getUserId());
        if(bdapApp.getContactedWith().length() == 0) {
        	bdapApp.setContactedWith(null);
        }
        //complete first task
        workflowInfoDto.setExecutionId(workflow.getProcessInstanceId());
        workflowInfoDto.setCheck(AppActionType.APPROVE_INDEX.getCode());
        WorkflowInfoDto workflowInfo = workflowService.completeTask(workflowInfoDto);
        String assignee = workflowInfo.getAssignee();
        String assignGroup = workflowInfo.getAssignGroup();
        if (AppConstants.CHECK_DEPT.equals(assignGroup)) {
            bdapApp.setAssignGroup(user.getDept().getDeptName());
        } else {
            bdapApp.setAssignGroup(assignGroup);
        }
        bdapApp.setAssignee(assignee);
        bdapApp.setTask(workflowInfo.getTask());
        bdapAppService.insertBdapApp(bdapApp);
        
        BdapComment bdapComment = new BdapComment();
        bdapComment.setAppId(bdapApp.getId());
        bdapComment.setVersion(1);
        bdapComment.setCreatedBy(user.getUserId());
//		bdapComment.setRemarks(remark);
        bdapComment.setCreatedTime(new Date());
        bdapComment.setActionEvent(AppConstants.MAKE);
        bdapComment.setActionType(AppActionType.SUBMIT_INDEX.getCode());
        bdapComment.setAssignee(user.getUserName());
        bdapComment.setAssignGroup(user.getDept().getDeptName());
        bdapCommentService.insertBdapComment(bdapComment);

        return bdapApp.getId();
    }


    /**
     * 新增保存answers
     *
     * @throws ServletException
     * @throws IOException
     */
    @Log(title = "", businessType = BusinessType.INSERT)
    @RequestMapping(value = "/save-qn-ans/{appId}/{formId}", method = RequestMethod.POST, consumes = {MediaType.APPLICATION_FORM_URLENCODED_VALUE, MediaType.MULTIPART_FORM_DATA_VALUE})
    @ResponseBody
    public AjaxResult saveQnAns(MultipartHttpServletRequest request, @PathVariable("appId") Integer appId, @PathVariable("formId") Long formId)
            throws IOException, ServletException {
        for (Entry<String, List<MultipartFile>> file : request.getMultiFileMap().entrySet()) {
            Long formQnId = Long.parseLong((file.getKey()));
            System.out.println("file: " + formQnId);
            String filename = file.getValue().get(0).getOriginalFilename();
            if ("".equals(filename) || filename.length() == 0) {
                break;
            }
            System.out.println("Uploaded: " + filename);
            MultipartFile target = file.getValue().get(0);
            String destStr = FilePathConstants.attachmentPath + File.separator + filename;
            File destFile = new File(destStr);
            target.transferTo(destFile);

            BdapFormQnAns formQnAns = new BdapFormQnAns();
            formQnAns.setAnsValue(filename);
            formQnAns.setFormId(formId);
            formQnAns.setFormQnId(formQnId);
            formQnAns.setVersion(1);
            formQnAns.setAppId(appId);
            formQnAns.setCreatedBy(ShiroUtils.getUserId());
            formQnAns.setCreatedTime(new Date());
            int result = bdapFormQnAnsService.insertBdapFormQnAns(formQnAns);
            if (!AjaxResult.success().equals(toAjax(result))) {
                return toAjax(result);
            }

            BdapAttachment attachment = new BdapAttachment();
            attachment.setAppId(appId);
            attachment.setFormQnAnsId(formQnAns.getId());
            attachment.setVersion(1);
            attachment.setFilePath(destStr);
            attachment.setFileName(filename);
            attachment.setFileSize(target.getSize() + "");
            attachment.setCreatedBy(ShiroUtils.getUserId());
            attachment.setCreatedTime(new Date());
            bdapAttachmentService.insertBdapAttachment(attachment);
        }

        Map<String, String[]> formData = request.getParameterMap();
        for (Entry<String, String[]> entry : formData.entrySet()) {
            String qnId = entry.getKey();
            if (!"pseudo".equals(qnId)) {
                Long formQnId = Long.parseLong(qnId);

                //save new formQnAns
                BdapFormQnAns formQnAns = new BdapFormQnAns();
                if (entry.getValue().length == 1) {
                    String qnAns = entry.getValue()[0];
                    formQnAns.setAnsValue(qnAns);
                } else {
                    String qnAns = String.join(",", entry.getValue());
                    formQnAns.setAnsValue(qnAns);
                }
                formQnAns.setFormId(formId);
                formQnAns.setFormQnId(formQnId);
                formQnAns.setVersion(1);
                formQnAns.setAppId(appId);

                formQnAns.setCreatedBy(ShiroUtils.getUserId());
                formQnAns.setCreatedTime(new Date());
                int result = bdapFormQnAnsService.insertBdapFormQnAns(formQnAns);
                if (!AjaxResult.success().equals(toAjax(result))) {
                    return toAjax(result);
                }
            } else {
                continue;
            }
        }
        return AjaxResult.success();
    }


    /**
     * 保存answers
     *
     * @throws ServletException
     * @throws IOException
     */
    @Log(title = "", businessType = BusinessType.INSERT)
    @RequestMapping(value = "/resubmit/{appId}/{formId}", method = RequestMethod.POST, consumes = {MediaType.APPLICATION_FORM_URLENCODED_VALUE, MediaType.MULTIPART_FORM_DATA_VALUE})
    @ResponseBody
    public AjaxResult reSubmit(MultipartHttpServletRequest request, @PathVariable("appId") Integer appId, @PathVariable("formId") Long formId)
            throws IOException, ServletException {
        for (Entry<String, List<MultipartFile>> file : request.getMultiFileMap().entrySet()) {
            Long formQnId = Long.parseLong((file.getKey()));
            System.out.println("file: " + formQnId);
            String filename = file.getValue().get(0).getOriginalFilename();
            System.out.println("Uploaded: " + filename);
            if ("".equals(filename) || filename.length() == 0) {
                break;
            }
            MultipartFile target = file.getValue().get(0);
            String destStr = "C:/Workspace/Projects/BdapAttachments/" + filename;
            File destFile = new File(destStr);
            target.transferTo(destFile);

            BdapFormQnAns formQnAns = new BdapFormQnAns();
            formQnAns.setAnsValue(filename);
            formQnAns.setFormId(formId);
            formQnAns.setFormQnId(formQnId);
            formQnAns.setVersion(1);
            formQnAns.setAppId(appId);

            formQnAns.setCreatedBy(ShiroUtils.getUserId());
            formQnAns.setCreatedTime(new Date());
            int result = bdapFormQnAnsService.insertBdapFormQnAns(formQnAns);
            if (!AjaxResult.success().equals(toAjax(result))) {
                return toAjax(result);
            }

            BdapAttachment attachment = new BdapAttachment();
            attachment.setAppId(appId);
            attachment.setFormQnAnsId(formQnAns.getId());
            attachment.setVersion(1);
            attachment.setFilePath(destStr);
            attachment.setFileName(filename);
            attachment.setFileSize(target.getSize() + "");
            attachment.setCreatedBy(ShiroUtils.getUserId());
            attachment.setCreatedTime(new Date());
            bdapAttachmentService.insertBdapAttachment(attachment);
        }

        Map<String, String[]> formData = request.getParameterMap();
        for (Entry<String, String[]> entry : formData.entrySet()) {
            String qnId = entry.getKey();
            if (!"pseudo".equals(qnId)) {
                Long formQnId = Long.parseLong(qnId);

                //save formQnAns
                BdapFormQnAns formQnAns = bdapFormQnAnsService.selectBdapFormQnAnsByQnIdAppId(formQnId, appId);
                if (entry.getValue().length == 1) {
                    String qnAns = entry.getValue()[0];
                    formQnAns.setAnsValue(qnAns);
                } else {
                    String qnAns = String.join(",", entry.getValue());
                    formQnAns.setAnsValue(qnAns);
                }
                formQnAns.setFormId(formId);
                formQnAns.setFormQnId(formQnId);
                formQnAns.setVersion(formQnAns.getVersion() + 1);
                formQnAns.setAppId(appId);

                formQnAns.setUpdatedBy(ShiroUtils.getUserId());
                formQnAns.setUpdatedTime(new Date());
                int result = bdapFormQnAnsService.updateBdapFormQnAns(formQnAns);
                if (!AjaxResult.success().equals(toAjax(result))) {
                    return toAjax(result);
                }
            } else {
                continue;
            }
        }

        return AjaxResult.success();
    }


    /**
     * 修改
     */
    @GetMapping("/edit/{id}")
    public String edit(@PathVariable("id") Integer id, ModelMap mmap) {
        BdapApp bdapApp = bdapAppService.selectBdapAppById(id);
        BdapBusiness biz = bdapBusinessService.selectBdapBusinessById(bdapApp.getBizId());
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        mmap.put("appId", id);
        mmap.put("bizId", bdapApp.getBizId());
        mmap.put("appStatus", bdapApp.getStatus());
        mmap.put("formId", biz.getFormId());
        mmap.put("username", user.getUserName());
        mmap.put("userDept", user.getDept().getDeptName());
        List<BdapFormQnAnsVo> formQnAnsList = bdapFormQnAnsService.listFormQnAnsByAppId(id);
        mmap.put("formQnAnsList", formQnAnsList);
        String actionCode = AppActionType.REJECT_INDEX.getCode();
        if(bdapApp.getStatus().equals(AppStatus.RETURN_INDEX.getCode())){
            actionCode = AppActionType.RETURN_INDEX.getCode();
        }
        BdapComment lastComment = bdapCommentService.getLastCommentByAppIdActionType(id, actionCode);
        mmap.put("comment", lastComment);
        return prefix + "/edit";
    }


    /**
     * 修改保存
     */
    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/edit/{action}")
    @ResponseBody
    public int editSave(@PathVariable("action") Integer action, BdapApp bdapApp) throws URISyntaxException {
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        BdapApp app = bdapAppService.selectBdapAppById(bdapApp.getId());
        bdapApp.setStatus(AppStatus.PROCESSING_INDEX.getCode());
        bdapApp.setAppUpdatedTime(new Date());
        bdapApp.setAppUpdatedBy(user.getUserId());
        //complete first task
        WorkflowInfoDto workflowInfoDto = new WorkflowInfoDto();
        workflowInfoDto.setExecutionId(app.getExecutionId());
        workflowInfoDto.setCheck(action + "");
        WorkflowInfoDto workflowInfo = workflowService.completeTask(workflowInfoDto);
        String assignee = workflowInfo.getAssignee();
        String assignGroup = workflowInfo.getAssignGroup();
        if (AppConstants.CHECK_DEPT.equals(assignGroup)) {
            bdapApp.setAssignGroup(user.getDept().getDeptName());
        } else {
            bdapApp.setAssignGroup(assignGroup);
        }
        bdapApp.setAssignee(assignee);
        bdapApp.setTask(workflowInfo.getTask());
        bdapAppService.updateBdapApp(bdapApp);

        BdapComment bdapComment = new BdapComment();
        bdapComment.setAppId(bdapApp.getId());
        bdapComment.setVersion(1);
        bdapComment.setCreatedBy(user.getUserId());
        bdapComment.setCreatedTime(new Date());
        bdapComment.setActionEvent(AppConstants.RESUBMIT);
        bdapComment.setActionType(AppActionType.RESUBMIT_INDEX.getCode());
        bdapComment.setAssignee(user.getUserName());
        bdapComment.setAssignGroup(user.getDept().getDeptName());
        bdapCommentService.insertBdapComment(bdapComment);
        return bdapApp.getId();
    }

    /**
     * 删除
     */
    @Log(title = "", businessType = BusinessType.DELETE)
    @PostMapping("/remove")
    @ResponseBody
    public AjaxResult remove(String ids) throws URISyntaxException {
        Long userId = ShiroUtils.getUserId();
        Long deptId = userService.getDeptIdByUserId(ShiroUtils.getUserId());
        BdapSysDept bdapSysDept = deptService.selectSysDeptById(deptId);
        BdapApp bdapApp = bdapAppService.selectBdapAppById(Integer.parseInt(ids));
        WorkflowInfoDto workflowInfoDto = new WorkflowInfoDto();
        workflowInfoDto.setExecutionId(bdapApp.getExecutionId());
        workflowInfoDto.setCheck(AppActionType.REJECT_INDEX.getCode());
        workflowService.completeTask(workflowInfoDto);
        bdapApp.setStatus(AppStatus.CLOSE_INDEX.getCode());
        bdapApp.setOwner(null);
        bdapApp.setAssignee(null);
        bdapApp.setAssignGroup(null);
        bdapApp.setAppUpdatedTime(new Date());
        bdapApp.setAppUpdatedBy(userId);
        bdapApp.setFinishedDep(bdapSysDept.getDeptName());
        bdapApp.setFinishedTime(new Date());
        bdapApp.setTask(null);
        return toAjax(bdapAppService.updateBdapApp(bdapApp));
    }

    /**
     * 查看workflow diagram
     */
    @RequestMapping(value = "/workflow-diagram/{executionId}", method = RequestMethod.GET, produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> getWorkflowDiagram(@PathVariable("executionId") String executionId) throws IOException {
        String filePath = FilePathConstants.outputPath + File.separator + executionId + ".png";
        BufferedImage image = ImageIO.read(new File(filePath));
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(image, "png", baos);
        byte[] res = baos.toByteArray();

        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(res);
    }

    /**
     * comment集合
     */
    @GetMapping("/list-comment/{appId}")
    @ResponseBody
    public List<BdapCommentVo> listComment(@PathVariable("appId") Integer appId) {
        List<BdapCommentVo> list = bdapCommentService.listCommentsByAppId(appId);
        return list;
    }
    
    /**
     * 查看下载
     */
    @RequestMapping(path = "/download/{fileId}", method = RequestMethod.GET)
    public String downloadFile(@PathVariable("fileId") Long fileId,
                               HttpServletRequest request, HttpServletResponse response) {
        BufferedInputStream bis = null;
        FileInputStream fis = null;
        try {
            BdapAttachment attach = bdapAttachmentService.selectBdapAttachmentById(fileId);
            OutputStream os = response.getOutputStream();
            response.setContentType("application/octet-stream");
            response.addHeader("Content-Disposition",
                    "attachment;fileName=" + new String(attach.getFileName().getBytes("UTF-8"), "ISO8859-1"));// 设置文件名
            byte[] buffer = new byte[1024];
            File file = new File(attach.getFilePath());
            if (file.exists()) {
                fis = new FileInputStream(file);
                bis = new BufferedInputStream(fis);
            }

            int i = bis.read(buffer);
            while (i != -1) {
                os.write(buffer, 0, i);
                i = bis.read(buffer);
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (bis != null) {
                try {
                    bis.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        return null;
    }

}
