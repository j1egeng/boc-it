package com.bocit.bdap.service.impl;

import java.util.*;

import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.domain.BdapComment;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.bdap.service.IBdapCommentService;
import com.bocit.bdap.service.IBdapWorkflowService;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.core.page.PageDomain;
import com.github.pagehelper.PageHelper;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysUserService;
import org.apache.ibatis.annotations.Param;
import org.apache.shiro.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.mapper.BdapAppMapper;
import com.bocit.bdap.service.IBdapAppService;
import com.bocit.common.core.text.Convert;
import org.springframework.transaction.annotation.Transactional;

/**
 * 服务层实现
 *
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapAppServiceImpl implements IBdapAppService {
    @Autowired
    private BdapAppMapper bdapAppMapper;

    @Autowired
    private IBdapCommentService bdapCommentService;

    @Autowired
    private IBdapWorkflowService workflowService;

    @Autowired
    private IBdapAppService bdapAppService;

    @Autowired
    private UserRealm userRealm;


    @Autowired
    private ISysUserService userService;

    /**
     * 查询信息
     *
     * @param id ID
     * @return 信息
     */
    @Override
    public BdapApp selectBdapAppById(Integer id) {
        return bdapAppMapper.selectBdapAppById(id);
    }

    @Override
    public BdapApp selectBdapAppByInstanceId(String id) {
        return bdapAppMapper.selectBdapAppByInstanceId(id);
    }

    /**
     * 查询列表
     *
     * @param bdapApp 信息
     * @return 集合
     */
    @Override
    public List<BdapApp> selectBdapAppList(BdapApp bdapApp) {

        return bdapAppMapper.selectBdapAppList(bdapApp);
    }

    /**
     * 新增
     *
     * @param bdapApp 信息
     * @return 结果
     */
    @Override
    public int insertBdapApp(BdapApp bdapApp) {
        return bdapAppMapper.insertBdapApp(bdapApp);
    }

    /**
     * 修改
     *
     * @param bdapApp 信息
     * @return 结果
     */
    @Override
    public int updateBdapApp(BdapApp bdapApp) {
        return bdapAppMapper.updateBdapApp(bdapApp);
    }

    /**
     * 删除对象
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    @Override
    public int deleteBdapAppByIds(String ids) {
        return bdapAppMapper.deleteBdapAppByIds(Convert.toStrArray(ids));
    }

    @Override
    public List<BdapApp> listApplicationByUserDeptId(Long userDeptId) {
        return bdapAppMapper.listApplicationByUserDeptId(userDeptId);
    }

    @Override
    public List<BdapApp> listAppsByUserIdAppStatus(Long id, String status) {
        //to be changed
        return null;
    }

    @Override
    public Integer countAppByDeptStatus(Long submittedDep, String status) {
        return bdapAppMapper.countAppByDeptStatus(submittedDep, status);
    }

    private String[] currentRoles() {
        return userRealm.geAuthorizationInfo(SecurityUtils.getSubject().getPrincipals()).toArray(new String[0]);
    }

    // PageHelper intercepts the next SELECT, so resolve Shiro roles before starting it.
    private void startTaskPage(PageDomain page, boolean processed) {
        if (page.getPageNum() == null || page.getPageSize() == null) {
            return;
        }
        String column = "a.submitted_time";
        if ("refNo".equals(page.getOrderByColumn())) {
            column = "a.ref_no";
        } else if ("params.bizName".equals(page.getOrderByColumn()) || "bizName".equals(page.getOrderByColumn())) {
            column = "b.biz_name";
        }
        String direction = "asc".equalsIgnoreCase(page.getIsAsc()) ? " ASC" : " DESC";
        String order = column + direction + ", a.id" + direction;
        // Two approvals of the same application are distinct events.
        PageHelper.startPage(page.getPageNum(), page.getPageSize(), processed ? order + ", m.id" + direction : order);
    }

    @Override
    public List<BdapApp> listAppByAssignee(PageDomain page) {
        SysUser user = ShiroUtils.getSysUser();
        String[] roles = currentRoles();
        if (roles.length == 0) {
            return Collections.emptyList();
        }
        startTaskPage(page, false);
        return bdapAppMapper.listAppByAssignee(user.getDept().getDeptName(), roles, user.getUserId());
    }

    @Override
    public List<BdapApp> listAppByOwner(PageDomain page) {
        SysUser user = ShiroUtils.getSysUser();
        String[] roles = currentRoles();
        if (roles.length == 0) {
            return Collections.emptyList();
        }
        startTaskPage(page, false);
        return bdapAppMapper.listAppByOwner(user.getDept().getDeptName(), roles);
    }

    @Override
    public List<BdapApp> listProcessedApp(PageDomain page) {
        SysUser user = ShiroUtils.getSysUser();
        String[] roles = currentRoles();
        if (roles.length == 0) {
            return Collections.emptyList();
        }
        startTaskPage(page, true);
        return bdapAppMapper.listProcessedApp(user.getDept().getDeptName(), roles);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AjaxResult processAppByIds(String ids, String actionStatus) {
        Integer[] apps = Convert.toIntArray(ids);
        int len = apps.length;
        int count = 0;
        try {
            for (Integer id : apps) {
                SysUser user = (SysUser) SecurityUtils.getSubject().getPrincipal();
                Long userId = ShiroUtils.getUserId();
                BdapComment bdapComment = new BdapComment();
                bdapComment.setAppId(id);
                bdapComment.setVersion(1);
                bdapComment.setCreatedBy(userId);
//		bdapComment.setRemarks(remark);
                bdapComment.setCreatedTime(new Date());
                bdapComment.setActionEvent(AppConstants.CHECK);
                bdapComment.setActionType(actionStatus);
                BdapApp bdapApp = bdapAppService.selectBdapAppById(id);
                String executionId = bdapApp.getExecutionId();
                WorkflowInfoDto workflowInfoDto = new WorkflowInfoDto();
                workflowInfoDto.setExecutionId(executionId);
                workflowInfoDto.setCheck(actionStatus);
                workflowService.completeTask(workflowInfoDto);
                WorkflowInfoDto workflowInfo = workflowService.searchInstanceStatus(workflowInfoDto);
                bdapComment.setAssignee(bdapApp.getAssignee());
                bdapComment.setAssignGroup(bdapApp.getAssignGroup());
                bdapCommentService.insertBdapComment(bdapComment);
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
                    }
                    bdapAppService.updateBdapApp(bdapApp);
                }
                count++;

            }
        } catch (Exception e) {
        }
        if (count == len) {
            return new AjaxResult(AjaxResult.Type.SUCCESS, "Successful");
        } else {
            return new AjaxResult(AjaxResult.Type.ERROR, "Failed");
        }

    }


    @Override
    public synchronized String getRefNo() {
        Map<String, String> ref = new HashMap<>();
        ref.put(AppConstants.REF_NO, null);
        bdapAppMapper.generateRefNo(ref);
        return ref.get(AppConstants.REF_NO);
    }

    @Override
    public List<BdapApp> selectBdapAppByBizId(Integer bizId) {
        return bdapAppMapper.selectBdapAppByBizId(bizId);
    }
}
