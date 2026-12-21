package com.bocit.bdap.service;

import com.bocit.bdap.domain.BdapWorkflow;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.core.domain.AjaxResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

public interface IBdapWorkflowService {

    public WorkflowInfoDto deployWorkflow(WorkflowInfoDto workflowInfoDto) throws URISyntaxException;

//    public List<WorkflowInfoDto> listAllWorkflowByCategory(String category) throws URISyntaxException;

    ResponseResult<Boolean> deleteDiagramById(@PathVariable(value = "Id", required = true) String Id) throws URISyntaxException;

    AjaxResult changeStatusById(@PathVariable(value = "Id", required = true) String Id) throws URISyntaxException;


    WorkflowInfoDto startWorkflow(@RequestBody WorkflowInfoDto workflowInfoDto) throws URISyntaxException;

    WorkflowInfoDto completeTask(@RequestBody WorkflowInfoDto workflowInfoDto) throws URISyntaxException;

    default WorkflowInfoDto operationHistory(WorkflowInfoDto request) {
        throw new UnsupportedOperationException("Workflow recovery requires operation history");
    }

    WorkflowInfoDto searchInstanceStatus(@RequestBody WorkflowInfoDto workflowInfoDto) throws URISyntaxException;


    public BdapWorkflow selectBdapWorkflowById(Integer id);

    /**
     * 查询列表
     *
     * @param bdapWorkflow 信息
     * @return 集合
     */
    public List<BdapWorkflow> selectBdapWorkflowList(BdapWorkflow bdapWorkflow);

    /**
     * 新增
     *
     * @param bdapWorkflow 信息
     * @return 结果
     */
    public int insertBdapWorkflow(BdapWorkflow bdapWorkflow);

    /**
     * 修改
     *
     * @param bdapWorkflow 信息
     * @return 结果
     */
    public int updateBdapWorkflow(BdapWorkflow bdapWorkflow);

    /**
     * 删除信息
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    public int deleteBdapWorkflowByIds(String ids);

    public int deleteBdapWorkflowById(Integer id);

    public BdapWorkflow selectBdapWorkflowByDeployId(String deployId);

}
