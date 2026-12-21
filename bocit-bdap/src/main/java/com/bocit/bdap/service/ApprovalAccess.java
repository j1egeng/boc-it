package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.mapper.BdapAppMapper;
import com.bocit.common.exception.BusinessException;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ApprovalAccess {
    private final BdapAppMapper apps;
    private final ISysUserService users;

    static void require(boolean valid, String message) {
        if (!valid) throw new BusinessException(message);
    }

    public SysUser actor() {
        return activeUser(ShiroUtils.getUserId());
    }

    SysUser activeUser(Long id) {
        require(id != null, "缺少用户编号");
        SysUser u = users.selectUserById(id);
        require(u != null && "0".equals(u.getStatus()) && "0".equals(u.getDelFlag())
                && u.getDept() != null && "0".equals(u.getDept().getStatus()), "用户或部门不可用");
        return u;
    }

    private List<String> roles(SysUser u) {
        return u.getRoles().stream().filter(r -> "0".equals(r.getStatus()))
                .map(r -> r.getRoleKey()).collect(Collectors.toList());
    }

    boolean candidate(BdapApp a, SysUser u) {
        return ApprovalState.of(a).isWork() && !u.getUserId().equals(a.getAppCreatedBy())
                && u.getDept().getDeptName().equals(a.getAssignGroup())
                && roles(u).contains(a.getAssignee());
    }

    public boolean owns(BdapApp a, SysUser u) {
        return candidate(a, u) && u.getUserId().equals(a.getOwnerId());
    }

    public boolean canTransfer(BdapApp a, SysUser u) {
        return owns(a, u) && ApprovalState.of(a).allows(AppActionType.REASSIGN_INDEX)
                && Long.valueOf(101).equals(u.getDeptId()) && roles(u).contains("developer");
    }

    public void requireApplicantTask(BdapApp a, SysUser u) {
        require(a != null && u.getUserId().equals(a.getAppCreatedBy())
                && u.getDeptId().equals(a.getSubmittedDep()) && u.getDept().getDeptName().equals(a.getAssignGroup())
                && ApprovalState.of(a).allows(AppActionType.RESUBMIT_INDEX),
                "仅申请人可操作当前退回的申请");
    }

    public BdapApp readable(Integer id) {
        return readable(apps.selectBdapAppById(id));
    }

    public BdapApp readable(BdapApp a) {
        SysUser u = actor();
        List<String> roles = roles(u);
        require(a != null && (u.getUserId().equals(a.getAppCreatedBy()) || candidate(a, u)
                || (!roles.isEmpty() && apps.hasHistory(a.getId(), u.getDept().getDeptName(), roles) > 0)),
                "申请不存在或无权查看");
        return a;
    }
}
