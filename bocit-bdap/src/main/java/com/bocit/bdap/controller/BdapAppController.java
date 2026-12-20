package com.bocit.bdap.controller;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.*;
import com.bocit.common.core.page.TableSupport;

import javax.imageio.ImageIO;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.domain.*;
import com.bocit.bdap.entity.vo.BdapCommentVo;
import com.bocit.bdap.entity.vo.BdapFormQnAnsVo;
import com.bocit.bdap.service.*;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;
import com.bocit.common.exception.BusinessException;
import com.bocit.system.domain.SysRole;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysRoleService;


import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartHttpServletRequest;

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
    private IBdapCommentService bdapCommentService;

    @Autowired
    private ApprovalAccess access;

    @Autowired
    private ApprovalService approvals;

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
    public TableDataInfo listPending() {
        return getDataTable(bdapAppService.listAppByAssignee(TableSupport.buildPageRequest()));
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
        mmap.put("userId", user.getUserId());
        mmap.put("reAssignFlag", reAssignFlag);
        return prefix + "/processing";
    }


    @RequestMapping("/listProcessing")
    @ResponseBody
    public TableDataInfo listProcessing() {
        return getDataTable(bdapAppService.listAppByOwner(TableSupport.buildPageRequest()));
    }


    @RequiresPermissions("bdap:bdapApp:view")
    @GetMapping("/processed")
    public String processed() {
        return prefix + "/processed";
    }


    @RequestMapping("/listProcessed")
    @ResponseBody
    public TableDataInfo listProcessed() {
        return getDataTable(bdapAppService.listProcessedApp(TableSupport.buildPageRequest()));
    }


    @PostMapping("/claim/{id}")
    @ResponseBody
    public AjaxResult claim(@PathVariable("id") Integer id, ApprovalCommand.Snapshot snapshot) throws Exception {
        snapshot.appId = id;
        return AjaxResult.success(approvals.execute(new ApprovalCommand(CLAIM, snapshot)));
    }

    @PostMapping("/release/{id}")
    @ResponseBody
    public AjaxResult release(@PathVariable("id") Integer id, ApprovalCommand.Snapshot snapshot) throws Exception {
        snapshot.appId = id;
        return AjaxResult.success(approvals.execute(new ApprovalCommand(RELEASE, snapshot)));
    }

    @GetMapping({"/detail/{id}", "/detail-view/{id}"})
    public String detail(@PathVariable("id") Integer appId, ModelMap mmap) {
        BdapApp bdapApp = access.readable(appId);
        mmap.put("canReview", access.owns(bdapApp, access.actor()));
        mmap.put("snapshot", bdapApp);
        mmap.put("appId", appId);
        mmap.put("appStatus", bdapApp.getStatus());
        mmap.put("appTask", bdapApp.getTask());
        mmap.put("refNo", bdapApp.getRefNo());
        BdapBusiness bdapBusiness = bdapBusinessService.selectBdapBusinessById(bdapApp.getBizId());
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
    public AjaxResult submitCheckForm(HttpServletRequest request, @PathVariable("appId") Integer appId,
            @PathVariable("formId") Long formId, @PathVariable("action") Integer action,
            ApprovalCommand.Snapshot snapshot) throws Exception {
        snapshot.appId = appId;
        ApprovalCommand cmd = new ApprovalCommand(REVIEW, snapshot);
        cmd.formId = formId;
        cmd.action = action;
        cmd.readAnswers(request.getParameterMap());
        return AjaxResult.success(approvals.execute(cmd));
    }

    @PostMapping("/processAll")
    @ResponseBody
    public AjaxResult processAll(@RequestBody List<ApprovalCommand.Snapshot> items) throws Exception {
        return batch(items, BATCH_APPROVE);
    }

    @PostMapping("/claimAll")
    @ResponseBody
    public AjaxResult claimAll(@RequestBody List<ApprovalCommand.Snapshot> items) throws Exception {
        return batch(items, CLAIM);
    }

    private AjaxResult batch(List<ApprovalCommand.Snapshot> items, ApprovalCommand.Type type) throws Exception {
        if (items == null || items.isEmpty() || items.size() > 100) return AjaxResult.error("请选择 1 至 100 条申请");
        Set<Integer> ids = new HashSet<>();
        Set<String> requests = new HashSet<>();
        for (ApprovalCommand.Snapshot item : items) {
            if (item == null || item.appId == null || !ids.add(item.appId) || !requests.add(item.requestId))
                return AjaxResult.error("批次中存在重复或无效的申请或操作号");
        }
        Map<Integer,String> failures = new LinkedHashMap<>();
        for (ApprovalCommand.Snapshot item : items) {
            ApprovalCommand cmd = new ApprovalCommand(type, item);
            if (type == BATCH_APPROVE) cmd.action = 2;
            try {
                approvals.execute(cmd);
            } catch (BusinessException e) {
                failures.put(item.appId, e.getMessage());
            }
        }
        return failures.isEmpty() ? AjaxResult.success() : AjaxResult.error("以下申请操作失败 " + failures, failures);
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
        mmap.put("bizId", bizId);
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
        BdapApp app = access.readable(appId);
        mmap.put("refNo", app.getRefNo());
        List<BdapFormQnAnsVo> formQnAnsList = bdapFormQnAnsService.listFormQnAnsByAppId(appId);
        mmap.put("formQnAnsList", formQnAnsList);
        mmap.put("contactedWith", app.getContactedWith());
        return prefix + "/quickview";
    }
    
    /**
     * 查看进度
     */
    @GetMapping("/check-progress/{appId}")
    public String checkProgress(@PathVariable("appId") Integer appId, ModelMap mmap) {
        mmap.put("appId", appId);
        mmap.put("executionId", access.readable(appId).getExecutionId());
        return prefix + "/checkProgress";
    }
    
    /**
     * 选择经办人
     */
    @GetMapping("/reassign/{appId}")
    public String reAssign(@PathVariable("appId") Integer appId, ModelMap mmap) {
        mmap.put("appId", appId);
        SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
        BdapApp app = access.readable(appId);
        if (!access.canTransfer(app, access.actor())) throw new BusinessException("无权重新分配");
        mmap.put("snapshot", app);
        SysRole sysRole = roleService.selectRoleByRoleKey(app.getAssignee());
        mmap.put("contactedWithUserList", userService.listUserByDeptIdAndRoleId(user.getDeptId(), sysRole.getRoleId()));
        return prefix + "/reassign";
    }

    @PostMapping("/reassign")
    @ResponseBody
    public AjaxResult reAssignSave(ApprovalCommand.Snapshot snapshot, Long targetId) throws Exception {
        ApprovalCommand cmd = new ApprovalCommand(REASSIGN, snapshot);
        cmd.targetId = targetId;
        return AjaxResult.success(approvals.execute(cmd));
    }

    @PostMapping("/add")
    @ResponseBody
    public AjaxResult addSave(MultipartHttpServletRequest request, Integer bizId, Long formId,
            String requestId) throws Exception {
        ApprovalCommand.Snapshot snapshot = new ApprovalCommand.Snapshot();
        snapshot.requestId = requestId;
        ApprovalCommand cmd = new ApprovalCommand(CREATE, snapshot);
        cmd.bizId = bizId;
        return saveApplication(cmd, formId, request);
    }

    private AjaxResult saveApplication(ApprovalCommand cmd, Long formId, MultipartHttpServletRequest request)
            throws Exception {
        cmd.formId = formId;
        cmd.readAnswers(request.getParameterMap());
        cmd.readFiles(request.getFileMap());
        return AjaxResult.success(approvals.execute(cmd));
    }

    /**
     * 修改
     */
    @GetMapping("/edit/{id}")
    public String edit(@PathVariable("id") Integer id, ModelMap mmap) {
        BdapApp bdapApp = access.readable(id);
        access.requireApplicantTask(bdapApp, access.actor());
        mmap.put("snapshot", bdapApp);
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


    @PostMapping("/edit/{action}")
    @ResponseBody
    public AjaxResult editSave(@PathVariable("action") Integer action, ApprovalCommand.Snapshot snapshot,
            Long formId, MultipartHttpServletRequest request) throws Exception {
        ApprovalCommand cmd = new ApprovalCommand(RESUBMIT, snapshot);
        cmd.action = action;
        return saveApplication(cmd, formId, request);
    }

    @PostMapping("/remove")
    @ResponseBody
    public AjaxResult remove(ApprovalCommand.Snapshot snapshot) throws Exception {
        return AjaxResult.success(approvals.execute(new ApprovalCommand(CLOSE, snapshot)));
    }

    /**
     * 查看workflow diagram
     */
    @RequestMapping(value = "/workflow-diagram/{executionId}", method = RequestMethod.GET, produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> getWorkflowDiagram(@PathVariable("executionId") String executionId) throws IOException {
        access.readable(bdapAppService.selectBdapAppByInstanceId(executionId));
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
        access.readable(appId);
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
        BdapAttachment attach = bdapAttachmentService.selectBdapAttachmentById(fileId);
        if (attach == null) throw new BusinessException("附件不存在");
        access.readable(attach.getAppId());
        try {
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
