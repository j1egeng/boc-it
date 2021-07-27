package com.bocit.bdap.service.impl;

import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.constants.InterfaceUrlConstant;
import com.bocit.bdap.domain.BdapWorkflow;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.bdap.mapper.BdapWorkflowMapper;
import com.bocit.bdap.service.IBdapWorkflowService;
import com.bocit.bdap.service.micro.WorkflowService;
import com.bocit.bdap.util.FileToCreateUtil;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.enums.ConfigKey;
import com.bocit.system.service.ISysConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

@Service
public class BdapWorkflowServiceImpl implements IBdapWorkflowService {

    @Autowired
    WorkflowService workflowService;

    @Autowired
    BdapWorkflowMapper bdapWorkflowMapper;

    @Autowired
    InterfaceUrlConstant interfaceUrlConstant;

    @Autowired
    private ISysConfigService configService;


    @Override
    public WorkflowInfoDto deployWorkflow(WorkflowInfoDto workflowInfoDto) throws URISyntaxException {
        String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo());
        ResponseResult<WorkflowInfoDto> workflowInfoDtoResponseResult = workflowService.deployWorkflow(new URI(url),workflowInfoDto);
        WorkflowInfoDto data = workflowInfoDtoResponseResult.getData();
        return data;
    }

//    @Override
//    public List<WorkflowInfoDto> listAllWorkflowByCategory(String category) throws URISyntaxException {
//        String url=interfaceUrlConstant.getFilePath();
//        ResponseResult<List<WorkflowInfoDto>> workflowInfoDtoResponseResult = workflowService.listAllWorkflow(new URI(url),category);
//        List<WorkflowInfoDto> data = workflowInfoDtoResponseResult.getData();
//        for (WorkflowInfoDto workflowInfoDto : data) {
//            String diagramName = workflowInfoDto.getDiagramName();
//            String resourceName = workflowInfoDto.getResourceName();
//            String path = FilePathConstants.workflowPath;
//            File diagramFile = new File(path + diagramName);
//            File resourceFile = new File(path + resourceName);
//            System.out.println(diagramFile.getName());
//            if (!diagramFile.exists() && !resourceFile.exists()) {
//                FileToCreateUtil.getFile(workflowInfoDto.getDiagramBytes(), path, diagramName);
//                FileToCreateUtil.getFile(workflowInfoDto.getResourceBytes(), path, resourceName);
//            }
//        }
//        return data;
//    }


    @Override
    public ResponseResult<Boolean> deleteDiagramById(String id) throws URISyntaxException {
//        String url=interfaceUrlConstant.getFilePath();
        String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo());

        ResponseResult<Boolean> responseResult = workflowService.deleteDiagramById(new URI(url),id);
        return  responseResult;
    }

    @Override
    public AjaxResult changeStatusById(String Id) throws URISyntaxException {
//        String url=interfaceUrlConstant.getFilePath();
        String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo());

        ResponseResult<Boolean> responseResult = workflowService.changeStatusById(new URI(url),Id);
        if(responseResult.getData()){
            return new AjaxResult(AjaxResult.Type.SUCCESS, "Successful");
        }else{
            return new AjaxResult(AjaxResult.Type.ERROR, responseResult.getMessage());
        }
    }


    @Override
    public WorkflowInfoDto startWorkflow(WorkflowInfoDto workflowInfoDto) throws URISyntaxException {
//        String url=interfaceUrlConstant.getFilePath();
        String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo());

        return workflowService.startWorkflow(new URI(url),workflowInfoDto).getData();
    }

    @Override
    public WorkflowInfoDto completeTask(WorkflowInfoDto workflowInfoDto) throws URISyntaxException {
//        String url=interfaceUrlConstant.getFilePath();
        String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo());

        ResponseResult<WorkflowInfoDto> workflowInfoDtoResponseResult = workflowService.completeTask(new URI(url),workflowInfoDto);
        WorkflowInfoDto data = workflowInfoDtoResponseResult.getData();
        byte[] diagramBytes = data.getDiagramBytes();
        String diagramName = data.getDiagramName();
        FileToCreateUtil.getFile(diagramBytes, FilePathConstants.outputPath, workflowInfoDto.getExecutionId() + ".png");
        return data;
    }


    @Override
    public WorkflowInfoDto searchInstanceStatus(WorkflowInfoDto workflowInfoDto) throws URISyntaxException {
//        String url=interfaceUrlConstant.getFilePath();
        String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo());

        return workflowService.searchInstanceStatus(new URI(url),workflowInfoDto).getData();
    }

    @Override
    public BdapWorkflow selectBdapWorkflowById(Integer id) {
        return bdapWorkflowMapper.selectBdapWorkflowById(id);
    }

    @Override
    public List<BdapWorkflow> selectBdapWorkflowList(BdapWorkflow bdapWorkflow) {
        return bdapWorkflowMapper.selectBdapWorkflowList(bdapWorkflow);
    }

    @Override
    public int insertBdapWorkflow(BdapWorkflow bdapWorkflow) {
        return bdapWorkflowMapper.insertBdapWorkflow(bdapWorkflow);
    }

    @Override
    public int updateBdapWorkflow(BdapWorkflow bdapWorkflow) {
        return bdapWorkflowMapper.updateBdapWorkflow(bdapWorkflow);
    }

    @Override
    public int deleteBdapWorkflowByIds(String ids) {
        return 0;
    }

    @Override
    public int deleteBdapWorkflowById(Integer id) {
        return bdapWorkflowMapper.deleteBdapWorkflowById(id);
    }

    @Override
    public BdapWorkflow selectBdapWorkflowByDeployId(String deployId) {
        return bdapWorkflowMapper.selectBdapWorkflowByDeployId(deployId);
    }


}
