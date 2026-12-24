package com.bocit.bdap.service.impl;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.mapper.BdapAppMapper;
import com.bocit.bdap.service.ApprovalAccess;
import com.bocit.common.core.page.PageDomain;
import com.bocit.framework.shiro.realm.UserRealm;
import com.bocit.system.domain.SysDept;
import com.bocit.system.domain.SysUser;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import junit.framework.TestCase;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;

public class DeferredJoinQueryTest extends TestCase {

    @Override
    protected void tearDown() {
        PageHelper.clearPage();
        ThreadContext.unbindSubject();
    }

    private static PageDomain page(Integer num, Integer size, String col, String asc) {
        PageDomain p = new PageDomain();
        p.setPageNum(num);
        p.setPageSize(size);
        p.setOrderByColumn(col);
        p.setIsAsc(asc);
        return p;
    }

    private static SysUser user(long id, String deptName) {
        SysDept dept = new SysDept();
        dept.setDeptName(deptName);
        SysUser u = new SysUser();
        u.setUserId(id);
        u.setUserName("Reviewer " + id);
        u.setDept(dept);
        return u;
    }

    private static void bindUser(SysUser u) {
        PrincipalCollection principals = new SimplePrincipalCollection(u, "test");
        Subject subject = (Subject) Proxy.newProxyInstance(
                Subject.class.getClassLoader(),
                new Class<?>[]{Subject.class},
                (proxy, method, args) -> {
                    if ("getPrincipal".equals(method.getName())) return u;
                    if ("getPrincipals".equals(method.getName())) return principals;
                    return null;
                });
        ThreadContext.bind(subject);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = BdapAppServiceImpl.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static BdapAppServiceImpl service(boolean deferred, List<String> calls, Map<String, Object> stub, SysUser actor, Set<String> roles) throws Exception {
        BdapAppMapper mapper = (BdapAppMapper) Proxy.newProxyInstance(
                BdapAppMapper.class.getClassLoader(),
                new Class<?>[]{BdapAppMapper.class},
                (proxy, method, args) -> {
                    calls.add(method.getName() + ":" + Arrays.deepToString(args));
                    Object val = stub.get(method.getName());
                    if (val != null) return val;
                    if (method.getReturnType() == long.class) return 0L;
                    return Collections.emptyList();
                });

        UserRealm realm = new UserRealm() {
            @Override
            public Set<String> geAuthorizationInfo(PrincipalCollection principals) {
                return roles;
            }
        };

        ApprovalAccess access = new ApprovalAccess(mapper, null) {
            @Override
            public SysUser actor() {
                return actor;
            }

            @Override
            public boolean owns(BdapApp app, SysUser u) {
                return app != null && u != null && Objects.equals(app.getOwnerId(), u.getUserId());
            }

            @Override
            public boolean canTransfer(BdapApp app, SysUser u) {
                return owns(app, u);
            }
        };

        BdapAppServiceImpl svc = new BdapAppServiceImpl();
        setField(svc, "bdapAppMapper", mapper);
        setField(svc, "userRealm", realm);
        setField(svc, "access", access);
        setField(svc, "deferredJoin", deferred);
        return svc;
    }

    public void testCanDeferOnlyAppliesToDefaultSubmittedTimeSort() throws Exception {
        BdapAppServiceImpl on = service(true, new ArrayList<>(), Collections.emptyMap(), user(2L, "ITD"), Collections.singleton("checker"));
        assertTrue(on.canDefer(page(1, 50, null, "desc")));
        assertTrue(on.canDefer(page(1, 50, "", "asc")));
        assertTrue(on.canDefer(page(2, 20, "submittedTime", "desc")));
        assertFalse(on.canDefer(page(1, 50, "refNo", "desc")));
        assertFalse(on.canDefer(page(1, 50, "params.bizName", "asc")));
        assertFalse(on.canDefer(page(1, 50, "bizName", "asc")));
        assertFalse(on.canDefer(page(0, 50, "submittedTime", "desc")));
        assertFalse(on.canDefer(null));

        BdapAppServiceImpl off = service(false, new ArrayList<>(), Collections.emptyMap(), user(2L, "ITD"), Collections.singleton("checker"));
        assertFalse(off.canDefer(page(1, 50, "submittedTime", "desc")));
    }

    public void testDeferredPendingWrapsPageTotalAndClampsOutOfRangePage() throws Exception {
        SysUser u = user(2L, "ITD");
        bindUser(u);
        List<String> calls = new ArrayList<>();
        BdapApp row = new BdapApp();
        row.setId(99);
        Map<String, Object> stub = new HashMap<>();
        stub.put("countAppByAssignee", 45L);
        stub.put("listAppByAssigneeDeferred", Collections.singletonList(row));

        BdapAppServiceImpl svc = service(true, calls, stub, u, Collections.singleton("checker"));
        // Requesting page 9 with total=45, pageSize=20 clamps to lastPage=3 (offset=40), matching pagehelper.reasonable=true.
        List<BdapApp> res = svc.listAppByAssignee(page(9, 20, "submittedTime", "desc"));

        assertTrue(res instanceof Page);
        assertEquals(45L, new PageInfo<>(res).getTotal());
        assertEquals(1, res.size());
        assertNull("Must not leave PageHelper ThreadLocal active", PageHelper.getLocalPage());
        assertEquals(2, calls.size());
        assertTrue(calls.get(0).startsWith("countAppByAssignee:"));
        assertTrue(calls.get(1).contains("listAppByAssigneeDeferred:") && calls.get(1).contains(", false, 40, 20]"));
    }

    public void testDeferredEmptyResultSkipsDetailQuery() throws Exception {
        SysUser u = user(47L, "ITD");
        bindUser(u);
        List<String> calls = new ArrayList<>();
        Map<String, Object> stub = Collections.singletonMap("countProcessedApp", 0L);

        BdapAppServiceImpl svc = service(true, calls, stub, u, Collections.singleton("empty_role"));
        List<BdapApp> res = svc.listProcessedApp(page(1, 50, "submittedTime", "desc"));

        assertEquals(0L, new PageInfo<>(res).getTotal());
        assertTrue(res.isEmpty());
        assertEquals(1, calls.size());
        assertTrue(calls.get(0).startsWith("countProcessedApp:"));
    }

    public void testDeferredProcessingPreservesActionPermissionFlags() throws Exception {
        SysUser u = user(2L, "ITD");
        bindUser(u);
        List<String> calls = new ArrayList<>();
        BdapApp app = new BdapApp();
        app.setId(101);
        app.setStatus("p");
        app.setTask("usertask2");
        app.setOwnerId(2L);
        app.setOwner("Reviewer 2");

        Map<String, Object> stub = new HashMap<>();
        stub.put("countAppByOwner", 1L);
        stub.put("listAppByOwnerDeferred", Collections.singletonList(app));

        BdapAppServiceImpl svc = service(true, calls, stub, u, Collections.singleton("checker"));
        List<BdapApp> res = svc.listAppByOwner(page(1, 20, "submittedTime", "asc"));

        assertEquals(1L, new PageInfo<>(res).getTotal());
        assertEquals(Boolean.TRUE, res.get(0).getParams().get("canApprove"));
        assertEquals(Boolean.TRUE, res.get(0).getParams().get("canTransfer"));
        assertTrue(calls.get(1).contains(", true, 0, 20]"));
    }

    public void testNonDefaultSortFallsBackToOriginalPageHelperQuery() throws Exception {
        SysUser u = user(2L, "ITD");
        bindUser(u);
        List<String> calls = new ArrayList<>();
        BdapAppServiceImpl svc = service(true, calls, Collections.emptyMap(), u, Collections.singleton("checker"));

        svc.listAppByAssignee(page(1, 20, "params.bizName", "asc"));

        assertEquals(1, calls.size());
        assertTrue(calls.get(0).startsWith("listAppByAssignee:"));
        assertNotNull(PageHelper.getLocalPage());
        assertEquals("b.biz_name ASC, a.id ASC", PageHelper.getLocalPage().getOrderBy());
    }
}
