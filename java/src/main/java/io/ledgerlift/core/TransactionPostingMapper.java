package io.ledgerlift.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Pure mapping of a transaction posting request to a double-entry journal,
 * mirroring upstream {@code BTXNPOST}.
 *
 * <p>This class performs no I/O and does not mutate balances. Posting-level
 * validation (GL accounts, balance, posting count) remains the responsibility
 * of {@link PostingValidator}.</p>
 */
public final class TransactionPostingMapper {

    public static final String CHANNEL = "TXN";
    public static final int MAX_SPLIT_LEGS = 20;

    public static final Set<String> SUPPORTED_GL_CODES =
            Set.of("1000", "2000", "3000", "4000", "4100", "5100", "7000");

    public TransactionPostingResult map(TransactionPostingRequest request) {
        if (request == null) {
            return TransactionPostingResult.reject("TRANSACTION REQUEST REQUIRED");
        }

        boolean reversal = "RT".equals(request.status()) || "RV".equals(request.status());
        String type = stripTrailingSpaces(request.type());

        List<Posting> postings;
        switch (type) {
            case "DEPOSIT" -> postings = deposit(request, reversal);
            case "WITHDRAW" -> postings = withdraw(request, reversal);
            case "TRANSFER" -> postings = transfer(request, reversal);
            case "FEE" -> postings = fee(request, reversal);
            case "CREDDISB" -> postings = creditDisbursement(request, reversal);
            case "CREDREPY" -> postings = creditRepayment(request, reversal);
            case "CREDFEE" -> postings = creditFee(request, reversal);
            case "CREDWOFF" -> postings = creditWriteOff(request, reversal);
            case "CREDCHRG" -> postings = creditCharge(request);
            case "CREDREF" -> postings = creditChargeRefund(request);
            case "SPLITPIX" -> {
                return splitPix(request, reversal);
            }
            case "PIXOUT" -> postings = pixOut(request, reversal);
            case "PIXIN" -> postings = pixIn(request, reversal);
            default -> {
                return TransactionPostingResult.reject("UNKNOWN TXN TYPE");
            }
        }

        return TransactionPostingResult.ok(journal(request, postings));
    }

    private static List<Posting> deposit(TransactionPostingRequest request, boolean reversal) {
        long amount = request.amountPaise();
        if (reversal) {
            return List.of(
                    posting(request, "2000", 'D', amount, request.dst()),
                    posting(request, "1000", 'C', amount, ""));
        }
        return List.of(
                posting(request, "1000", 'D', amount, ""),
                posting(request, "2000", 'C', amount, request.dst()));
    }

    private static List<Posting> withdraw(TransactionPostingRequest request, boolean reversal) {
        long amount = request.amountPaise();
        if (reversal) {
            return List.of(
                    posting(request, "1000", 'D', amount, ""),
                    posting(request, "2000", 'C', amount, request.src()));
        }
        return List.of(
                posting(request, "2000", 'D', amount, request.src()),
                posting(request, "1000", 'C', amount, ""));
    }

    private static List<Posting> transfer(TransactionPostingRequest request, boolean reversal) {
        long amount = request.amountPaise();
        if (reversal) {
            return List.of(
                    posting(request, "2000", 'D', amount, request.dst()),
                    posting(request, "2000", 'C', amount, request.src()));
        }
        return List.of(
                posting(request, "2000", 'D', amount, request.src()),
                posting(request, "2000", 'C', amount, request.dst()));
    }

    private static List<Posting> fee(TransactionPostingRequest request, boolean reversal) {
        long amount = request.amountPaise();
        if (reversal) {
            return List.of(
                    posting(request, "4000", 'D', amount, ""),
                    posting(request, "2000", 'C', amount, request.src()));
        }
        return List.of(
                posting(request, "2000", 'D', amount, request.src()),
                posting(request, "4000", 'C', amount, ""));
    }

    private static List<Posting> pixOut(TransactionPostingRequest request, boolean reversal) {
        long amount = request.amountPaise();
        if (reversal) {
            return List.of(
                    posting(request, "7000", 'D', amount, request.dst()),
                    posting(request, "2000", 'C', amount, request.src()));
        }
        return List.of(
                posting(request, "2000", 'D', amount, request.src()),
                posting(request, "7000", 'C', amount, request.dst()));
    }

    private static List<Posting> pixIn(TransactionPostingRequest request, boolean reversal) {
        long amount = request.amountPaise();
        if (reversal) {
            return List.of(
                    posting(request, "2000", 'D', amount, request.dst()),
                    posting(request, "7000", 'C', amount, request.src()));
        }
        return List.of(
                posting(request, "7000", 'D', amount, request.src()),
                posting(request, "2000", 'C', amount, request.dst()));
    }

    private static List<Posting> creditDisbursement(
            TransactionPostingRequest request, boolean reversal) {
        List<Posting> postings = new ArrayList<>();
        postings.add(posting(request, "3000", 'D', request.principalPaise(), request.facility()));
        postings.add(posting(request, "2000", 'C', request.principalPaise(), request.dst()));
        if (request.feePaise() > 0L) {
            postings.add(posting(request, "2000", 'D', request.feePaise(), request.dst()));
            postings.add(posting(request, "4000", 'C', request.feePaise(), ""));
        }
        return invertIfReversal(postings, reversal);
    }

    private static List<Posting> creditRepayment(
            TransactionPostingRequest request, boolean reversal) {
        List<Posting> postings = new ArrayList<>();
        if (request.feePaise() > 0L) {
            postings.add(posting(request, "2000", 'D', request.feePaise(), request.src()));
            postings.add(posting(request, "4000", 'C', request.feePaise(), ""));
        }
        if (request.interestPaise() > 0L) {
            postings.add(posting(request, "2000", 'D', request.interestPaise(), request.src()));
            postings.add(posting(request, "4100", 'C', request.interestPaise(), ""));
        }
        if (request.principalPaise() > 0L) {
            postings.add(posting(request, "2000", 'D', request.principalPaise(), request.src()));
            postings.add(posting(request, "3000", 'C', request.principalPaise(), request.facility()));
        }
        return invertIfReversal(postings, reversal);
    }

    private static List<Posting> creditFee(TransactionPostingRequest request, boolean reversal) {
        List<Posting> postings = List.of(
                posting(request, "2000", 'D', request.amountPaise(), request.src()),
                posting(request, "4000", 'C', request.amountPaise(), ""));
        return invertIfReversal(postings, reversal);
    }

    private static List<Posting> creditWriteOff(
            TransactionPostingRequest request, boolean reversal) {
        List<Posting> postings = List.of(
                posting(request, "5100", 'D', request.amountPaise(), ""),
                posting(request, "3000", 'C', request.amountPaise(), request.facility()));
        return invertIfReversal(postings, reversal);
    }

    private static List<Posting> creditCharge(TransactionPostingRequest request) {
        return List.of(
                posting(request, "3000", 'D', request.amountPaise(), request.facility()),
                posting(request, "2000", 'C', request.amountPaise(), ""));
    }

    private static List<Posting> creditChargeRefund(TransactionPostingRequest request) {
        return List.of(
                posting(request, "2000", 'D', request.amountPaise(), ""),
                posting(request, "3000", 'C', request.amountPaise(), request.facility()));
    }

    private static TransactionPostingResult splitPix(
            TransactionPostingRequest request, boolean reversal) {
        int splitCount = request.splitCount();
        if (splitCount < 1 || splitCount > MAX_SPLIT_LEGS) {
            return TransactionPostingResult.reject("INVALID SPLIT LEG COUNT");
        }

        List<SplitLeg> legs = request.splitLegs();
        long sum = 0L;
        for (int i = 0; i < splitCount; i++) {
            SplitLeg leg = i < legs.size() ? legs.get(i) : null;
            if (leg == null
                    || leg.amountPaise() <= 0L
                    || leg.destination() == null
                    || leg.destination().isBlank()) {
                return TransactionPostingResult.reject("INVALID SPLIT LEG");
            }
            try {
                sum = Math.addExact(sum, leg.amountPaise());
            } catch (ArithmeticException overflow) {
                return TransactionPostingResult.reject("SPLIT POST NOT BALANCED");
            }
        }
        if (sum != request.amountPaise()) {
            return TransactionPostingResult.reject("SPLIT POST NOT BALANCED");
        }

        List<Posting> postings = new ArrayList<>(splitCount + 1);
        postings.add(posting(
                request,
                "2000",
                reversal ? 'C' : 'D',
                request.amountPaise(),
                request.src()));
        for (int i = 0; i < splitCount; i++) {
            SplitLeg leg = legs.get(i);
            String glCode = "PARTICIPANT".equals(stripTrailingSpaces(leg.role()))
                    ? "7000"
                    : "2000";
            postings.add(posting(
                    request,
                    glCode,
                    reversal ? 'D' : 'C',
                    leg.amountPaise(),
                    leg.destination()));
        }
        return TransactionPostingResult.ok(journal(request, postings));
    }

    private static List<Posting> invertIfReversal(List<Posting> postings, boolean reversal) {
        if (!reversal) {
            return postings;
        }
        List<Posting> inverted = new ArrayList<>(postings.size());
        for (Posting posting : postings) {
            inverted.add(new Posting(
                    posting.glCode(),
                    posting.dc() == 'D' ? 'C' : 'D',
                    posting.amountPaise(),
                    posting.entity(),
                    posting.currency(),
                    posting.description(),
                    posting.valueDate()));
        }
        return inverted;
    }

    private static Journal journal(TransactionPostingRequest request, List<Posting> postings) {
        return new Journal(
                nz(request.journalId()),
                nz(request.txnId()),
                nz(request.type()),
                nz(request.bizDate()),
                CHANNEL,
                nz(request.operator()),
                nz(request.corr()),
                nz(request.request()),
                postings,
                request.role());
    }

    private static Posting posting(
            TransactionPostingRequest request,
            String glCode,
            char dc,
            long amountPaise,
            String entity) {
        return new Posting(
                glCode,
                dc,
                amountPaise,
                nz(entity),
                nz(request.currency()),
                nz(request.description()),
                nz(request.bizDate()));
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }

    private static String stripTrailingSpaces(String value) {
        if (value == null) {
            return "";
        }
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == ' ') {
            end--;
        }
        return value.substring(0, end);
    }
}
