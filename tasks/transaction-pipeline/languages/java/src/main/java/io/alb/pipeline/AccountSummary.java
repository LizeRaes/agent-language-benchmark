package io.alb.pipeline;

public final class AccountSummary {
    public final String accountId;
    public final long netCents;
    public final long postedCount;
    public final long rejectedCount;

    public AccountSummary(String accountId, long netCents, long postedCount, long rejectedCount) {
        this.accountId = accountId;
        this.netCents = netCents;
        this.postedCount = postedCount;
        this.rejectedCount = rejectedCount;
    }
}
