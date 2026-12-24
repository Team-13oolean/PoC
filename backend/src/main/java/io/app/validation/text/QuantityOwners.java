package io.app.validation.text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntPredicate;

import io.app.validation.text.Token.Kind;

/**
 * Assegna a ogni codice articolo le possibili quantità del suo segmento, secondo la posizione: in
 * "AB-123 e 5 pezzi di CD-456" il 5 è di CD-456. Se la posizione non basta, il numero è conteso e
 * rende dubbi entrambi i codici.
 */
final class QuantityOwners {

    /** Separano un articolo dal successivo. */
    private static final Set<String> SEPARATOR_WORDS =
            Set.of("e", "ed", "poi", "più", "piu", "inoltre", "anche", "mentre", "invece");
    private static final Set<String> SEPARATOR_SYMBOLS = Set.of(",", "+", "-", "|");

    private final OrderText text;
    private final QuantityWords words;
    /** Per ogni codice, le posizioni delle parole che ne riguardano la quantità. */
    private final Map<Integer, Set<Integer>> owned = new HashMap<>();
    private final Set<Integer> contested = new TreeSet<>();

    /** @param isRelevant vero per le posizioni dei numeri e delle parole che riguardano una quantità */
    QuantityOwners(OrderText text, QuantityWords words, IntPredicate isRelevant) {
        this.text = text;
        this.words = words;
        int from = 0;
        for (int i = 1; i <= text.tokens().size(); i++) {
            if (i == text.tokens().size() || text.at(i).segment() != text.at(from).segment()) {
                assign(from, i, isRelevant);
                from = i;
            }
        }
    }

    /** Posizioni in ordine crescente. */
    List<Integer> of(int code) {
        return List.copyOf(owned.get(code));
    }

    boolean isContested(int index) {
        return contested.contains(index);
    }

    private void assign(int from, int to, IntPredicate isRelevant) {
        List<Integer> codes = new ArrayList<>();
        for (int i = from; i < to; i++) {
            if (text.at(i).kind() == Kind.CODE) {
                codes.add(i);
                owned.put(i, new TreeSet<>());
            }
        }
        if (codes.isEmpty()) {
            return;
        }
        List<Gap> undecided = new ArrayList<>();
        int next = 0;
        for (int i = from; i < to; i++) {
            if (next < codes.size() && codes.get(next) == i) {
                next++;
            } else if (isRelevant.test(i)) {
                if (next == 0) {
                    own(codes.get(0), i);
                } else if (next == codes.size()) {
                    own(codes.get(next - 1), i);
                } else {
                    Gap gap = new Gap(codes.get(next - 1), i, codes.get(next));
                    Integer owner = owner(gap);
                    if (owner != null) {
                        own(owner, i);
                    } else {
                        undecided.add(gap);
                    }
                }
            }
        }
        assignUndecided(codes, undecided);
    }

    /** Un numero tra due codici. */
    private record Gap(int left, int index, int right) {
    }

    private void own(int code, int index) {
        owned.get(code).add(index);
    }

    private Integer owner(Gap gap) {
        boolean free = isFree(gap.index(), gap.right());
        int correction = lastCorrection(gap);
        if (gap.index() <= correction || text.at(gap.index()).isWord(QuantityWords.REGRETS)) {
            return gap.left();
        }
        if (correction >= 0) {
            // "10 AB-123, anzi 20 CD-456" oppure "10 AB-123, anzi 20, e 5 CD-456"
            return free ? gap.right() : gap.left();
        }
        if (isFollowedByCode(gap)) {
            return gap.right();
        }
        boolean freeBefore = isFree(gap.left(), gap.index());
        return free == freeBefore ? null : Integer.valueOf(free ? gap.right() : gap.left());
    }

    private int lastCorrection(Gap gap) {
        for (int i = gap.right() - 1; i > gap.left(); i--) {
            if (text.at(i).isWord(QuantityWords.CORRECTION)) {
                return i;
            }
        }
        return -1;
    }

    /** "5 pezzi di CD-456": la quantità è di sicuro del codice che segue. */
    private boolean isFollowedByCode(Gap gap) {
        int i = gap.index() + 1;
        if (words.isUnit(text.at(i))) {
            i++;
        }
        return i + 1 == gap.right() && text.at(i).isWord(QuantityWords.OF);
    }

    /** Vero se tra le due posizioni non c'è un separatore. */
    private boolean isFree(int from, int to) {
        for (int i = from + 1; i < to; i++) {
            if (text.at(i).isWord(SEPARATOR_WORDS) || text.at(i).isSymbol(SEPARATOR_SYMBOLS)) {
                return false;
            }
        }
        return true;
    }

    /**
     * "AB-123 5 CD-456 3": il 5 può essere di entrambi, ma solo se ogni quantità segue il suo codice
     * ce n'è una a testa.
     */
    private void assignUndecided(List<Integer> codes, List<Gap> undecided) {
        boolean left = givesOneEach(codes, undecided, true);
        boolean right = givesOneEach(codes, undecided, false);
        for (Gap gap : undecided) {
            if (left != right && text.at(gap.index()).isNumeric()) {
                own(left ? gap.left() : gap.right(), gap.index());
            } else {
                own(gap.left(), gap.index());
                own(gap.right(), gap.index());
                contested.add(gap.index());
            }
        }
    }

    private boolean givesOneEach(List<Integer> codes, List<Gap> undecided, boolean left) {
        return codes.stream().allMatch(code -> {
            long decided = owned.get(code).stream().filter(i -> text.at(i).isNumeric()).count();
            long added = undecided.stream()
                    .filter(gap -> text.at(gap.index()).isNumeric())
                    .filter(gap -> (left ? gap.left() : gap.right()) == code).count();
            return decided + added == 1;
        });
    }
}
