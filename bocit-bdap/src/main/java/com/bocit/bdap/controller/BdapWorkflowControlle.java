package com.bocit.bdap.controller;

import com.bocit.bdap.Enums.WorkflowStatus;
import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.constants.InterfaceUrlConstant;
import com.bocit.bdap.domain.BdapBusiness;
import com.bocit.bdap.domain.BdapWorkflow;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.bdap.service.IBdapBusinessService;
import com.bocit.bdap.service.IBdapWorkflowService;
import com.bocit.bdap.service.micro.WorkflowService;
import com.bocit.bdap.util.FileToCreateUtil;
import com.bocit.common.annotation.Log;
import com.bocit.common.core.controller.BaseController;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.core.page.TableDataInfo;
import com.bocit.common.enums.BusinessType;
import com.bocit.common.utils.poi.ExcelUtil;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.system.domain.SysUser;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import javax.imageio.ImageIO;

@Controller
@RequestMapping("/bdap/manage/workflow")
public class BdapWorkflowControlle extends BaseController {
    private String prefix = "bdap/bdapWorkflow";

    @Autowired
    private IBdapWorkflowService bdapWorkflowService;

    @Autowired
    UserRealm userRealm;



    @RequiresPermissions("bdap:bdapWorkflow:view")
    @GetMapping()
    public String bdapBusiness() {
        return prefix + "/bdapWorkflow";
    }

    /**
     * 查询列表
     */
    @PostMapping("/list")
    @ResponseBody
    public TableDataInfo list(BdapWorkflow bdapWorkflow) {
        startPage();
        List<BdapWorkflow> bdap = bdapWorkflowService.selectBdapWorkflowList(bdapWorkflow);
        return getDataTable(bdap);
    }


    /**
     * 导出列表
     */
    @PostMapping("/export")
    @ResponseBody
    public AjaxResult export(BdapBusiness bdapBusiness) {
        ExcelUtil<BdapBusiness> util = new ExcelUtil<BdapBusiness>(BdapBusiness.class);
        List<BdapBusiness> list = new ArrayList<>();
        return util.exportExcel(list, "bdapWorkflow");
    }

    /**
     * 新增
     */
    @GetMapping("/add")
    public String add(ModelMap map) {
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
    public AjaxResult addSave(Long createdBy, String fileName, String category, MultipartFile[] file) throws IOException, URISyntaxException {
        WorkflowInfoDto workflowInfoDto = new WorkflowInfoDto();
        workflowInfoDto.setCategory(category);
        workflowInfoDto.setCreatedBy(createdBy + "");
        workflowInfoDto.setName(fileName);
        String path = FilePathConstants.workflowPath;
        BdapWorkflow bdapWorkflow = new BdapWorkflow();

        for (MultipartFile multipartFile : file) {
            int length = multipartFile.getOriginalFilename().length();
            if (AppConstants.BPMN.equals(multipartFile.getOriginalFilename().substring(length - 4, length))) {
                workflowInfoDto.setResourceName(multipartFile.getOriginalFilename());
                workflowInfoDto.setResourceBytes(multipartFile.getBytes());
            } else {
                workflowInfoDto.setDiagramName(multipartFile.getOriginalFilename());
                workflowInfoDto.setDiagramBytes(multipartFile.getBytes());
                String diagramName = multipartFile.getOriginalFilename();
                FileToCreateUtil.getFile(multipartFile.getBytes(), path, diagramName);
                bdapWorkflow.setDiagramName(multipartFile.getOriginalFilename());
            }
        }
        WorkflowInfoDto workflowInfo = bdapWorkflowService.deployWorkflow( workflowInfoDto);

        bdapWorkflow.setCategory(category);
        bdapWorkflow.setCreatedBy(createdBy);
        bdapWorkflow.setDeployId(workflowInfo.getDeploymentId());
        bdapWorkflow.setCreatedTime(new Date());
        bdapWorkflow.setStatus(WorkflowStatus.VALID_INDEX.getCode());
        bdapWorkflow.setWorkflowName(fileName);
        bdapWorkflow.setVersion(1);
        bdapWorkflowService.insertBdapWorkflow(bdapWorkflow);
        return toAjax(1);
    }

    /**
     * 修改
     */
    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Integer id, ModelMap mmap) {
        BdapWorkflow bdapWorkflow = bdapWorkflowService.selectBdapWorkflowById(id);
        String diagramPath = "file:\\\\" + FilePathConstants.workflowPath + bdapWorkflow.getDiagramName();
        mmap.put("workflowImage", diagramPath);
        mmap.put("workflowId", id);

        return prefix + "/detail";
    }


    @GetMapping("/status/{id}")
    @ResponseBody
    public AjaxResult changeStatus(@PathVariable("id") Integer id) throws URISyntaxException {
        BdapWorkflow bdapWorkflow = bdapWorkflowService.selectBdapWorkflowById(id);
        bdapWorkflowService.changeStatusById(bdapWorkflow.getDeployId());
        if (WorkflowStatus.VALID_INDEX.getCode().equals(bdapWorkflow.getStatus())) {
            bdapWorkflow.setStatus(WorkflowStatus.INVALID_INDEX.getCode());
        } else {
            bdapWorkflow.setStatus(WorkflowStatus.VALID_INDEX.getCode());
        }

        return toAjax(bdapWorkflowService.updateBdapWorkflow(bdapWorkflow));
    }

    /**
     * 修改保存
     */
    @Log(title = "", businessType = BusinessType.UPDATE)
    @PostMapping("/edit")
    @ResponseBody
    public AjaxResult editSave(BdapBusiness bdapBusiness) {
        return toAjax(1);
    }

    /**
     * 删除
     */
    @RequiresPermissions("bdap:bdapWorkflow:remove")
    @Log(title = "", businessType = BusinessType.DELETE)
    @PostMapping("/remove/{id}")
    @ResponseBody
    public AjaxResult remove(@PathVariable(value = "id") Integer id) throws URISyntaxException {
        BdapWorkflow bdapWorkflow = bdapWorkflowService.selectBdapWorkflowById(id);
        ResponseResult<Boolean> responseResult = bdapWorkflowService.deleteDiagramById(bdapWorkflow.getDeployId());
        AjaxResult ajaxResult;
        if (responseResult.getCode() == 0) {
            bdapWorkflowService.deleteBdapWorkflowById(id);
            return ajaxResult = new AjaxResult(AjaxResult.Type.SUCCESS, responseResult.getMessage());
        } else {
            return ajaxResult = new AjaxResult(AjaxResult.Type.ERROR, responseResult.getMessage());
        }
    }

    @RequestMapping(value = "/workflow-diagram/{workflowId}", method = RequestMethod.GET, produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> getWorkflowDiagram(@PathVariable("workflowId") Integer workflowId) throws IOException {
        BdapWorkflow bdapWorkflow = bdapWorkflowService.selectBdapWorkflowById(workflowId);
        String filePath = FilePathConstants.workflowPath + File.separator + bdapWorkflow.getDiagramName();
        BufferedImage image = ImageIO.read(new File(filePath));
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(image, "png", baos);
        byte[] res = baos.toByteArray();

        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(res);
    }

}