package com.bocit.bdap.service.impl;

import java.util.*;

import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.service.ApprovalState;
import com.bocit.bdap.service.ApprovalAccess;
import com.bocit.common.core.page.PageDomain;
import com.github.pagehelper.PageHelper;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.domain.SysUser;
import org.apache.shiro.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.mapper.BdapAppMapper;
import com.bocit.bdap.service.IBdapAppService;
import com.bocit.common.core.text.Convert;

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
    private UserRealm userRealm;

    @Autowired
    private ApprovalAccess access;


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
        String[] roles = currentRoles();
        if (roles.length == 0) {
            return Collections.emptyList();
        }
        SysUser actor = access.actor();
        startTaskPage(page, false);
        List<BdapApp> rows = bdapAppMapper.listAppByOwner(actor.getDept().getDeptName(), roles, actor.getUserId());
        for (BdapApp row : rows) {
            row.getParams().put("canApprove", access.owns(row, actor)
                    && ApprovalState.of(row).allows(AppActionType.APPROVE_INDEX));
            row.getParams().put("canTransfer", access.canTransfer(row, actor));
        }
        return rows;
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
