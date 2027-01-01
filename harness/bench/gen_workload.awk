# Deterministic LedgerLift benchmark workload generator.
#
# Emits the golden journal format consumed by both the upstream COBOL driver
# (harness/bench/cobol_bench_driver.cbl) and the Java core driver
# (harness/bench/BenchJava.java):
#
#   JRN|<journalId>|<txnId>|<type>|<bizDate>|<channel>|<operator>|<corr>|<request>
#   PST|<glCode>|<dc>|<amount>|<entity>|<currency>|<description>|<valueDate>
#
# Every journal has exactly 50 balanced postings (25 debit/credit pairs) and
# uses valid chart-of-accounts codes, positive amounts well inside the
# PIC S9(15)V99 range, and unique journal IDs. The pseudo-random sequence is a
# Park-Miller generator (state * 16807 mod 2147483647) whose intermediate
# products fit exactly in IEEE-754 doubles, so it produces the same workload on
# every awk implementation for a given seed.
#
# Required variables: accounts, journals, postings, seed.
BEGIN {
    if (accounts < 1 || journals < 1) {
        print "gen_workload.awk: accounts and journals must be >= 1" > "/dev/stderr"
        exit 2
    }
    if (seed <= 0) {
        print "gen_workload.awk: seed must be positive" > "/dev/stderr"
        exit 2
    }
    if (postings != journals * 50) {
        print "gen_workload.awk: postings must equal journals * 50" > "/dev/stderr"
        exit 2
    }

    rng = seed % 2147483647
    if (rng == 0) {
        rng = 1
    }

    debit_gl[1] = "2000"
    debit_gl[2] = "1000"
    debit_gl[3] = "4000"
    debit_gl[4] = "3000"
    credit_gl[1] = "1000"
    credit_gl[2] = "2000"
    credit_gl[3] = "5000"
    credit_gl[4] = "4100"

    bizdate = "20261002"
    valuedate = "20261002"
    currency = "BRL"
    channel = "TXN"
    operator = "OP01"

    pairs = 25
    for (j = 1; j <= journals; j++) {
        if (j % 2 == 0) {
            jtype = "TRANSFER"
        } else {
            jtype = "DEPOSIT"
        }
        printf "JRN|J%011d|T%011d|%s|%s|%s|%s|CORR%010d|REQ%010d\n",
            j, j, jtype, bizdate, channel, operator, j, j
        for (k = 1; k <= pairs; k++) {
            amount_paise = 100 + int(rnd() % 99999901)
            whole = int(amount_paise / 100)
            frac = amount_paise - whole * 100
            amount_text = sprintf("%d.%02d", whole, frac)
            debit_entity = int(rnd() % accounts) + 1
            credit_entity = int(rnd() % accounts) + 1
            descr = sprintf("BENCH %07d %02d", j, k)
            printf "PST|%s|D|%s|A%010d|%s|%s|%s\n",
                debit_gl[(k - 1) % 4 + 1], amount_text, debit_entity,
                currency, descr, valuedate
            printf "PST|%s|C|%s|A%010d|%s|%s|%s\n",
                credit_gl[(k - 1) % 4 + 1], amount_text, credit_entity,
                currency, descr, valuedate
        }
    }
}

function rnd(   ) {
    rng = (rng * 16807) % 2147483647
    return rng
}
