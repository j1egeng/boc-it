package com.bocit.bdap.service;

/** Result of preparing a durable workflow operation: newly accepted, already done, or already in recovery. */
final class PreparedOperation {
    enum Kind { NEW, DONE, EXISTING }

    final Kind kind;
    final Integer appId;
    final String recoveryState;

    private PreparedOperation(Kind kind, Integer appId, String recoveryState) {
        this.kind = kind;
        this.appId = appId;
        this.recoveryState = recoveryState;
    }

    static PreparedOperation accepted() {
        return new PreparedOperation(Kind.NEW, null, "PENDING");
    }

    static PreparedOperation done(Integer appId) {
        return new PreparedOperation(Kind.DONE, appId, "DONE");
    }

    static PreparedOperation existing(String recoveryState) {
        return new PreparedOperation(Kind.EXISTING, null, recoveryState);
    }
}
