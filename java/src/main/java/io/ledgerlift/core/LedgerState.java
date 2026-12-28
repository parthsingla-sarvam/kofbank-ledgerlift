package io.ledgerlift.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure in-memory ledger state: chart of accounts, account balances, persisted
 * journals, postings log entries, and recovery stage markers.
 *
 * <p>No file I/O, clock, or randomness is used. The state is intentionally
 * mutable so a {@link PostingEngine} can apply the journal-first sequence and
 * tests can inspect intermediate crash states.</p>
 */
public final class LedgerState {

    private final Map<String, GlAccount> glAccounts = new LinkedHashMap<>();
    private final Map<String, AccountBalance> balances = new LinkedHashMap<>();
    private final Map<String, Journal> journals = new LinkedHashMap<>();
    private final List<PostingLogEntry> postingsLog = new ArrayList<>();
    private final Map<String, Character> stages = new LinkedHashMap<>();
    private boolean chartOfAccountsPresent = true;

    public LedgerState() {
    }

    public LedgerState(Collection<GlAccount> accounts) {
        if (accounts != null) {
            for (GlAccount account : accounts) {
                addGlAccount(account);
            }
        }
    }

    public boolean hasChartOfAccounts() {
        return chartOfAccountsPresent;
    }

    public void setChartOfAccountsPresent(boolean present) {
        this.chartOfAccountsPresent = present;
    }

    public void addGlAccount(GlAccount account) {
        Objects.requireNonNull(account, "account");
        glAccounts.put(account.code(), account);
    }

    public GlAccount removeGlAccount(String code) {
        return glAccounts.remove(code);
    }

    public GlAccount glAccount(String code) {
        return glAccounts.get(code);
    }

    public boolean hasGlAccount(String code) {
        return glAccounts.containsKey(code);
    }

    public Map<String, GlAccount> glAccounts() {
        return Collections.unmodifiableMap(glAccounts);
    }

    public Set<String> glCodes() {
        return Collections.unmodifiableSet(glAccounts.keySet());
    }

    public AccountBalance balance(String accountId) {
        return balances.get(accountId);
    }

    public void putBalance(AccountBalance balance) {
        Objects.requireNonNull(balance, "balance");
        balances.put(balance.accountId(), balance);
    }

    public Map<String, AccountBalance> balances() {
        return Collections.unmodifiableMap(balances);
    }

    public Journal journal(String journalId) {
        return journals.get(journalId);
    }

    public boolean hasJournal(String journalId) {
        return journals.containsKey(journalId);
    }

    public void appendJournal(Journal journal) {
        Objects.requireNonNull(journal, "journal");
        journals.put(journal.journalId(), journal);
    }

    public Map<String, Journal> journals() {
        return Collections.unmodifiableMap(journals);
    }

    public void appendPosting(PostingLogEntry entry) {
        Objects.requireNonNull(entry, "entry");
        postingsLog.add(entry);
    }

    public List<PostingLogEntry> postingsLog() {
        return Collections.unmodifiableList(postingsLog);
    }

    public List<String> postingLogLines() {
        List<String> lines = new ArrayList<>(postingsLog.size());
        for (PostingLogEntry entry : postingsLog) {
            lines.add(entry.toLogLine());
        }
        return Collections.unmodifiableList(lines);
    }

    public long countPostingsForJournal(String journalId) {
        String target = journalId == null ? "" : journalId.trim();
        long count = 0L;
        for (PostingLogEntry entry : postingsLog) {
            String entryJournalId = entry.journalId() == null ? "" : entry.journalId().trim();
            if (entryJournalId.equals(target)) {
                count++;
            }
        }
        return count;
    }

    public Character stage(String journalId) {
        return stages.get(journalId);
    }

    public void markStage(String journalId, char stage) {
        stages.put(journalId, stage);
    }

    public Map<String, Character> stages() {
        return Collections.unmodifiableMap(stages);
    }
}
