package com.bocit.bdap.service.micro;

import com.alibaba.fastjson.JSON;
import com.bocit.bdap.entity.dto.ResponseResult;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import java.net.URI;
import java.util.List;

@Service
public class WorkflowServiceImpl implements WorkflowService {
    @Override
    public ResponseResult<WorkflowInfoDto> deployWorkflow(URI uri, WorkflowInfoDto workflowInfoDto) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(uri+"/boc-core/workflow/deployWorkflow");
                // Add query parameter

        RestTemplate restTemplate = new RestTemplate();
        ResponseResult<WorkflowInfoDto> responseResult = restTemplate.postForObject(builder.toUriString(), workflowInfoDto, ResponseResult.class);
        String jsonList = JSON.toJSONString(responseResult.getData());
        WorkflowInfoDto workflowInfo = JSON.parseObject(jsonList, WorkflowInfoDto.class);
        responseResult.setData(workflowInfo);
        return responseResult;
    }

//    @Override
//    public ResponseResult<List<WorkflowInfoDto>> listAllWorkflow(URI uri, String category) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/listAllWorkflowByCategory/"+category);
//
//        RestTemplate restTemplate = new RestTemplate();
//        ResponseResult<List<WorkflowInfoDto>> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
//        String jsonList = JSON.toJSONString(responseResult.getData());
//        List<WorkflowInfoDto> workflowInfo = JSON.parseArray(jsonList, WorkflowInfoDto.class);
//        responseResult.setData(workflowInfo);
//        return responseResult;
//    }
//
//    @Override
//    public ResponseResult<String> getDiagramById(URI uri, String Id) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/getDiagramById/"+Id)
//                // Add query parameter
//                .queryParam("Id", Id);
//
//        RestTemplate restTemplate = new RestTemplate();
//        ResponseResult<String> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
//        return responseResult;
//    }

//    @Override
//    public String deployWorkflow2(URI uri, String name) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/deployWorkflow2/"+name)
//                // Add query parameter
//                .queryParam("name", name);
//
//        RestTemplate restTemplate = new RestTemplate();
//        String responseResult = restTemplate.getForObject(builder.toUriString(), String.class);
//        return responseResult;
//    }

    @Override
    public ResponseResult<Boolean> deleteDiagramById(URI uri, String Id) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(uri+"/boc-core/workflow/deleteDiagramById/"+Id)
                // Add query parameter
                .queryParam("Id", Id);

        RestTemplate restTemplate = new RestTemplate();
        ResponseResult<Boolean> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
        return responseResult;
    }

    @Override
    public ResponseResult<Boolean> changeStatusById(URI uri, String Id) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(uri+"/boc-core/workflow/changeStatusById/"+Id);
                // Add query parameter

        RestTemplate restTemplate = new RestTemplate();
        ResponseResult<Boolean> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
        return responseResult;
    }

//    @Override
//    public ResponseResult<List<WorkflowInfoDto>> listAllActiveWorkflowByCategory(URI uri, String category) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/listAllActiveWorkflowByCategory/"+category)
//                // Add query parameter
//                .queryParam("category", category);
//
//        RestTemplate restTemplate = new RestTemplate();
//        ResponseResult<List<WorkflowInfoDto>> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
//        String jsonList = JSON.toJSONString(responseResult.getData());
//        List<WorkflowInfoDto> workflowInfo = JSON.parseArray(jsonList, WorkflowInfoDto.class);
//        responseResult.setData(workflowInfo);
//        return responseResult;
//    }

    @Override
    public ResponseResult<WorkflowInfoDto> startWorkflow(URI uri, WorkflowInfoDto workflowInfoDto) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(uri+"/boc-core/workflow/startInstanceByKey");
                // Add query parameter
        RestTemplate restTemplate = new RestTemplate();
        ResponseResult<WorkflowInfoDto> responseResult = restTemplate.postForObject(builder.toUriString(), workflowInfoDto, ResponseResult.class);
        String jsonList = JSON.toJSONString(responseResult.getData());
        WorkflowInfoDto workflowInfo = JSON.parseObject(jsonList, WorkflowInfoDto.class);
        responseResult.setData(workflowInfo);
        return responseResult;
    }

    @Override
    public ResponseResult<WorkflowInfoDto> completeTask(URI uri, WorkflowInfoDto workflowInfoDto) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(uri+"/boc-core/workflow/completeTask");
                // Add query parameter

        RestTemplate restTemplate = new RestTemplate();
        ResponseResult<WorkflowInfoDto> responseResult = restTemplate.postForObject(builder.toUriString(), workflowInfoDto, ResponseResult.class);
        String jsonList = JSON.toJSONString(responseResult.getData());
        WorkflowInfoDto workflowInfo = JSON.parseObject(jsonList, WorkflowInfoDto.class);
        responseResult.setData(workflowInfo);
        return responseResult;
    }

//    @Override
//    public ResponseResult<List<String>> selectInstance(URI uri, String assignee) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/selectInstance/"+assignee)
//                // Add query parameter
//                .queryParam("assignee", assignee);
//
//        RestTemplate restTemplate = new RestTemplate();
//        ResponseResult<List<String>> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
//        return responseResult;
//    }

//    @Override
//    public ResponseResult<List<String>> selectHistoryInstance(URI uri, WorkflowInfoDto workflowInfoDto) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/selectHistoryInstance");
//                // Add query parameter
//
//        RestTemplate restTemplate = new RestTemplate();
//        ResponseResult<List<String>> responseResult = restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
//        return responseResult;
//    }

    @Override
    public ResponseResult<WorkflowInfoDto> searchInstanceStatus(URI uri, WorkflowInfoDto workflowInfoDto) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(uri+"/boc-core/workflow/searchInstanceStatus");
                // Add query parameter

        RestTemplate restTemplate = new RestTemplate();
        ResponseResult<WorkflowInfoDto> responseResult = restTemplate.postForObject(builder.toUriString(), workflowInfoDto, ResponseResult.class);
        String jsonList = JSON.toJSONString(responseResult.getData());
        WorkflowInfoDto workflowInfo = JSON.parseObject(jsonList, WorkflowInfoDto.class);
        responseResult.setData(workflowInfo);
        return responseResult;
    }

//    @Override
//    public void closeInstanceById(URI uri, String id) {
//        UriComponentsBuilder builder = UriComponentsBuilder
//                .fromUriString(uri+"/boc-core/workflow/closeInstanceById/"+id)
//                // Add query parameter
//                .queryParam("id", id);
//
//        RestTemplate restTemplate = new RestTemplate();
//        restTemplate.getForObject(builder.toUriString(), ResponseResult.class);
//    }
}
