package com.bocit.bdap.service.micro;


import com.bocit.bdap.constants.InterfaceUrlConstant;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.net.URI;
import java.util.List;


//@FeignClient(name = "boc-core-service", url = "place-holder")
public interface WorkflowService {

        @RequestMapping("/boc-core/workflow/deployWorkflow")
        ResponseResult<WorkflowInfoDto> deployWorkflow(URI uri, @RequestBody WorkflowInfoDto workflowInfoDto);

//        @RequestMapping("/boc-core/workflow/listAllWorkflowByCategory/{category}")
//        ResponseResult<List<WorkflowInfoDto>> listAllWorkflow(URI uri,@PathVariable(value = "category", required = true) String category);

//
//        @RequestMapping("/boc-core/workflow/getDiagramById/{Id}")
//        ResponseResult<String> getDiagramById(URI uri,@PathVariable(value = "Id", required = true) String Id);

//        @RequestMapping("/boc-core/workflow/deployWorkflow2/{name}")
//        String deployWorkflow2(URI uri,@PathVariable(value = "name", required = true) String name);

        @RequestMapping("/boc-core/workflow/deleteDiagramById/{Id}")
        ResponseResult<Boolean> deleteDiagramById(URI uri,@PathVariable(value = "Id", required = true) String Id);

        @RequestMapping("/boc-core/workflow/changeStatusById/{Id}")
        ResponseResult<Boolean> changeStatusById(URI uri,@PathVariable(value = "Id", required = true) String Id);


//        @RequestMapping("/boc-core/workflow/listAllActiveWorkflowByCategory/{category}")
//        ResponseResult<List<WorkflowInfoDto>> listAllActiveWorkflowByCategory(URI uri,@PathVariable(value = "category", required = true) String category);

        @RequestMapping("/boc-core/workflow/startInstanceByKey")
        ResponseResult<WorkflowInfoDto> startWorkflow(URI uri,@RequestBody WorkflowInfoDto workflowInfoDto);

        @RequestMapping("/boc-core/workflow/completeTask")
        ResponseResult<WorkflowInfoDto> completeTask(URI uri,@RequestBody WorkflowInfoDto workflowInfoDto);

//        @RequestMapping("/boc-core/workflow/selectInstance/{assignee}")
//        ResponseResult<List<String>> selectInstance(URI uri,@PathVariable(value = "assignee", required = true) String assignee);

//        @RequestMapping("/boc-core/workflow/selectHistoryInstance")
//        ResponseResult<List<String>> selectHistoryInstance(URI uri,@RequestBody WorkflowInfoDto workflowInfoDto);

        @RequestMapping("/boc-core/workflow/searchInstanceStatus")
        ResponseResult<WorkflowInfoDto> searchInstanceStatus(URI uri,@RequestBody WorkflowInfoDto workflowInfoDto);

//        @RequestMapping("/boc-core/workflow/closeInstanceById/{id}")
//        void closeInstanceById(URI uri,@PathVariable(value = "id", required = true) String id);
}
