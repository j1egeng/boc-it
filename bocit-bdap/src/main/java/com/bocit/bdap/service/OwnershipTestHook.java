package com.bocit.bdap.service;

/**
 * Test-only hook executed after precheck+verify succeeds and before the short write transaction starts.
 * Defaults to NOOP unless an explicit local test barrier bean is registered.
 */
interface OwnershipTestHook {
    OwnershipTestHook NOOP = (cmd, snapshot) -> {};

    void afterVerifyBeforeCommit(ApprovalCommand cmd, OwnershipSnapshot snapshot);
}
