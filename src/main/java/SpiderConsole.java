// SpiderConsole.java
// Spider Solitaire console game (rendering shows compact card tokens without ids).
//
// Features (same as before):
// - Columns labeled 1..7 (col1 has 1 card ... col7 has 7 cards).
// - Alternating-color moves.
// - tofound command.
// - Unique card IDs and duplicate detection.
// - Time-limited solver for preferred winnable deals.
//
// Compile:
//   javac SpiderConsole.java
// Run:
//   java SpiderConsole

import java.util.*;
import java.util.stream.Collectors;

public class SpiderConsole {
    enum Suit { HEARTS, DIAMONDS, CLUBS, SPADES }

    static class Card {
        final Suit suit;
        final int rank; // 1 = Ace, 11 = J, 12 = Q, 13 = K
        boolean faceUp;
        final int id; // unique id per card (live cards positive; solver copies -1)

        private static int NEXT_ID = 1;

        Card(Suit suit, int rank, boolean faceUp) {
            this.suit = suit;
            this.rank = rank;
            this.faceUp = faceUp;
            this.id = NEXT_ID++;
        }

        // copy/solver ctor
        Card(Suit suit, int rank, boolean faceUp, int id) {
            this.suit = suit;
            this.rank = rank;
            this.faceUp = faceUp;
            this.id = id;
        }

        String shortName() {
            String r;
            switch (rank) {
                case 1: r="A"; break;
                case 11: r="J"; break;
                case 12: r="Q"; break;
                case 13: r="K"; break;
                default: r = Integer.toString(rank);
            }
            String s = suit.name().charAt(0) + "";
            return r + s;
        }

        // display for board (no id)
        String display() {
            return faceUp ? shortName() : "XX";
        }

        @Override
        public String toString() {
            // keep id in full toString for debugging/duplicate detection
            return (faceUp ? shortName() : "XX") + "#" + id;
        }
    }

    // Game fields
    List<Deque<Card>> tableau = new ArrayList<>();
    Deque<Card> stock = new ArrayDeque<>();
    Deque<Card> waste = new ArrayDeque<>();
    Map<Suit, Integer> foundations = new EnumMap<>(Suit.class);
    Card drawn = null;

    Random rng = new Random();

    final boolean REQUIRE_WINNABLE_DEAL = true;
    final int SOLVER_TIMEOUT_MS = 2000;
    final int MAX_DEAL_ATTEMPTS = 200;

    // init
    void init() {
        if (REQUIRE_WINNABLE_DEAL) {
            System.out.println("Generating deal (searching for a deal solvable within time budget)...");
            boolean ok = false;
            int attempts = 0;
            while (!ok && attempts < MAX_DEAL_ATTEMPTS) {
                attempts++;
                setupRandomDeal();
                checkNoDuplicateCards();
                GameState gs = new GameState(tableau, stock, waste, foundations, drawn);
                if (runSolver(gs, SOLVER_TIMEOUT_MS)) {
                    ok = true;
                    System.out.println("Found a solvable deal on attempt " + attempts + ".");
                    break;
                }
                if (attempts % 20 == 0) System.out.println("Attempts: " + attempts);
            }
            if (!ok) {
                System.out.println("No solvable deal found within attempt limit; using last generated deal.");
            }
        } else {
            setupRandomDeal();
            checkNoDuplicateCards();
        }
    }

    void setupRandomDeal() {
        tableau.clear();
        stock.clear();
        waste.clear();
        foundations.clear();
        drawn = null;
        for (int i = 0; i < 7; i++) tableau.add(new ArrayDeque<>());
        for (Suit s : Suit.values()) foundations.put(s, 0);

        List<Card> all = new ArrayList<>(104);
        for (int deck = 0; deck < 2; deck++) {
            for (Suit s : Suit.values()) {
                for (int r = 1; r <= 13; r++) {
                    all.add(new Card(s, r, false));
                }
            }
        }
        Collections.shuffle(all, rng);

        for (int col = 0; col < 7; col++) {
            for (int k = 0; k <= col; k++) {
                Card c = all.remove(all.size() - 1);
                c.faceUp = (k == col);
                tableau.get(col).addLast(c);
            }
        }
        for (Card c : all) stock.addLast(c);
    }

    // Rendering: uses Card.display() (no ids)
    void render() {
        System.out.println("=== Spider (console) ===");
        System.out.println("Foundations: " + Arrays.stream(Suit.values())
                .map(s -> s.name().charAt(0) + ":" + foundations.get(s))
                .collect(Collectors.joining(" ")));
        System.out.println("Stock: " + stock.size() + "  Waste: " + (waste.isEmpty() ? "empty" : waste.peekLast().display()));
        System.out.println("Drawn: " + (drawn == null ? "none" : drawn.display()));
        System.out.println();

        int maxHeight = tableau.stream().mapToInt(Deque::size).max().orElse(0);
        for (int row = 0; row < maxHeight; row++) {
            StringBuilder sb = new StringBuilder();
            for (int col = 0; col < 7; col++) {
                Deque<Card> d = tableau.get(col);
                Card c = null;
                if (row < d.size()) {
                    c = (Card) d.toArray()[row];
                }
                sb.append(String.format("%-8s", c == null ? "----" : c.display()));
            }
            System.out.println(sb.toString());
        }
        System.out.println("Cols indices:  1       2       3       4       5       6       7");
        System.out.println();
        System.out.println("Commands (columns 1..7, fromIndex is 1-based, 1 = bottom card):");
        System.out.println("  move fromCol fromIndex toCol   -> move sequence starting at fromIndex in column to toCol");
        System.out.println("  movew toCol                    -> move top of waste to column");
        System.out.println("  movewdraw toCol                -> move drawn card to column (if drawn exists)");
        System.out.println("  draw                           -> draw top card from stock (becomes drawn)");
        System.out.println("  waste                          -> move drawn card into waste (if drawn exists)");
        System.out.println("  returnw                        -> when stock empty and all in waste, restore waste to stock");
        System.out.println("  tofound <col|waste|drawn> [fromIndex] -> move single top card to foundation OR remove full 13-card K->A run from column");
        System.out.println("  show                           -> redraw board");
        System.out.println("  quit");
        System.out.println();
    }

    // Helpers
    static boolean isRed(Suit s) {
        return s == Suit.HEARTS || s == Suit.DIAMONDS;
    }

    static boolean validSequenceStatic(List<Card> seq) {
        if (seq.isEmpty()) return false;
        for (int i = 0; i < seq.size(); i++) {
            Card c = seq.get(i);
            if (!c.faceUp) return false;
            if (i > 0) {
                Card prev = seq.get(i - 1);
                if (prev.rank != c.rank + 1) return false;
                if (isRed(prev.suit) == isRed(c.suit)) return false;
            }
        }
        return true;
    }

    boolean validSequence(List<Card> seq) { return validSequenceStatic(seq); }

    boolean canPlaceOnDestination(Card bottomMoving, Deque<Card> dst) {
        if (dst.isEmpty()) return true;
        Card top = dst.peekLast();
        return top.faceUp && top.rank == bottomMoving.rank + 1 && (isRed(top.suit) != isRed(bottomMoving.suit));
    }

    void attemptAutoFlip(int col) {
        Deque<Card> d = tableau.get(col);
        if (!d.isEmpty()) {
            Card top = d.peekLast();
            if (!top.faceUp) top.faceUp = true;
        }
    }

    void checkAndRemoveCompleteSequence(int col) {
        Deque<Card> d = tableau.get(col);
        if (d.size() < 13) return;
        List<Card> tail = new ArrayList<>();
        Iterator<Card> it = d.descendingIterator();
        for (int i = 0; i < 13 && it.hasNext(); i++) tail.add(it.next());
        if (tail.size() < 13) return;
        Collections.reverse(tail);
        Suit s = tail.get(0).suit;
        for (int i = 0; i < 13; i++) {
            Card c = tail.get(i);
            if (!c.faceUp) return;
            if (c.suit != s) return;
            if (c.rank != i + 1) return;
        }
        for (int i = 0; i < 13; i++) d.removeLast();
        foundations.put(s, foundations.get(s) + 1);
        System.out.println("Completed and removed one " + s + " sequence (K->A).");
        if (!d.isEmpty()) {
            Card top = d.peekLast();
            if (!top.faceUp) top.faceUp = true;
        }
    }

    // Duplicate detection
    void checkNoDuplicateCards() {
        Map<Integer, List<String>> locations = new HashMap<>();
        for (int c = 0; c < tableau.size(); c++) {
            for (Card card : tableau.get(c)) {
                locations.computeIfAbsent(card.id, k -> new ArrayList<>()).add("tableau[" + (c + 1) + "]");
            }
        }
        for (Card card : stock) locations.computeIfAbsent(card.id, k -> new ArrayList<>()).add("stock");
        for (Card card : waste) locations.computeIfAbsent(card.id, k -> new ArrayList<>()).add("waste");
        if (drawn != null) locations.computeIfAbsent(drawn.id, k -> new ArrayList<>()).add("drawn");

        boolean ok = true;
        for (Map.Entry<Integer, List<String>> e : locations.entrySet()) {
            if (e.getValue().size() > 1) {
                ok = false;
                System.err.println("Duplicate card id=" + e.getKey() + " found in: " + e.getValue());
            }
        }
        if (!ok) {
            throw new IllegalStateException("Duplicate card instances detected; see stderr for details.");
        }
    }

    // Command processing
    void processCommand(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        try {
            switch (parts[0].toLowerCase()) {
                case "draw":
                    if (drawn != null) {
                        System.out.println("You already have a drawn card. Place it or waste it first.");
                    } else if (stock.isEmpty()) {
                        System.out.println("Stock empty. Use returnw when appropriate.");
                    } else {
                        drawn = stock.pollLast();
                        drawn.faceUp = true;
                        System.out.println("Drew: " + drawn.display());
                        checkNoDuplicateCards();
                    }
                    break;

                case "waste":
                    if (drawn == null) {
                        System.out.println("No drawn card to move to waste.");
                    } else {
                        waste.addLast(drawn);
                        System.out.println("Placed drawn into waste: " + drawn.display());
                        drawn = null;
                        checkNoDuplicateCards();
                    }
                    break;

                case "returnw":
                    if (!stock.isEmpty()) {
                        System.out.println("Stock not empty; can't return.");
                    } else if (waste.isEmpty()) {
                        System.out.println("Waste empty.");
                    } else {
                        List<Card> tmp = new ArrayList<>(waste);
                        waste.clear();
                        for (Card c : tmp) stock.addLast(c);
                        System.out.println("Returned waste to stock.");
                        checkNoDuplicateCards();
                    }
                    break;

                case "movewdraw":
                    if (parts.length < 2) { System.out.println("Usage: movewdraw toCol"); break; }
                    if (drawn == null) { System.out.println("No drawn card."); break; }
                    int toCol = Integer.parseInt(parts[1]) - 1;
                    if (toCol < 0 || toCol >= 7) { System.out.println("Invalid column."); break; }
                    Deque<Card> dest = tableau.get(toCol);
                    if (canPlaceOnDestination(drawn, dest)) {
                        dest.addLast(drawn);
                        drawn = null;
                        attemptAutoFlip(toCol);
                        checkAndRemoveCompleteSequence(toCol);
                        System.out.println("Placed drawn on column " + (toCol + 1));
                        checkNoDuplicateCards();
                    } else {
                        System.out.println("Invalid placement.");
                    }
                    break;

                case "movew":
                    if (parts.length < 2) { System.out.println("Usage: movew toCol"); break; }
                    if (waste.isEmpty()) { System.out.println("Waste empty."); break; }
                    int tc = Integer.parseInt(parts[1]) - 1;
                    if (tc < 0 || tc >= 7) { System.out.println("Invalid column."); break; }
                    Card topWaste = waste.peekLast();
                    Deque<Card> dest2 = tableau.get(tc);
                    if (canPlaceOnDestination(topWaste, dest2)) {
                        dest2.addLast(waste.removeLast());
                        attemptAutoFlip(tc);
                        checkAndRemoveCompleteSequence(tc);
                        System.out.println("Moved waste top to column " + (tc + 1));
                        checkNoDuplicateCards();
                    } else {
                        System.out.println("Invalid placement from waste.");
                    }
                    break;

                case "move":
                    if (parts.length < 4) { System.out.println("Usage: move fromCol fromIndex toCol"); break; }
                    int fromCol = Integer.parseInt(parts[1]) - 1;
                    int fromIndex = Integer.parseInt(parts[2]) - 1;
                    int toCol2 = Integer.parseInt(parts[3]) - 1;
                    if (fromCol < 0 || fromCol >= 7 || toCol2 < 0 || toCol2 >= 7) { System.out.println("Invalid column."); break; }
                    Deque<Card> src = tableau.get(fromCol);
                    Deque<Card> dst = tableau.get(toCol2);
                    if (fromIndex < 0 || fromIndex >= src.size()) { System.out.println("Invalid fromIndex."); break; }

                    List<Card> listSrc = new ArrayList<>(src);
                    List<Card> seq = new ArrayList<>(listSrc.subList(fromIndex, listSrc.size()));
                    if (!validSequence(seq)) {
                        System.out.println("Selected sequence invalid (must be faceUp, alternating colors, descending).");
                        break;
                    }

                    Card bottomMoving = seq.get(0);
                    if (!canPlaceOnDestination(bottomMoving, dst)) {
                        System.out.println("Invalid placement target.");
                        break;
                    }

                    // safe removal: remove exactly seq.size() cards from end of src
                    int removeCount = seq.size();
                    for (int i = 0; i < removeCount; i++) {
                        src.removeLast();
                    }
                    for (Card c : seq) dst.addLast(c);

                    if (!src.isEmpty()) {
                        Card top = src.peekLast();
                        if (!top.faceUp) top.faceUp = true;
                    }

                    attemptAutoFlip(toCol2);
                    checkAndRemoveCompleteSequence(toCol2);
                    System.out.println("Moved sequence from column " + (fromCol + 1) + " (index " + (fromIndex + 1) + ") to column " + (toCol2 + 1));
                    checkNoDuplicateCards();
                    break;

                case "tofound":
                    if (parts.length < 2) { System.out.println("Usage: tofound <col|waste|drawn> [fromIndex]"); break; }
                    String srcStr = parts[1].toLowerCase();
                    if (srcStr.equals("waste")) {
                        if (waste.isEmpty()) { System.out.println("Waste empty."); break; }
                        Card c = waste.peekLast();
                        int top = foundations.get(c.suit);
                        if (c.rank == top + 1) {
                            waste.removeLast();
                            foundations.put(c.suit, top + 1);
                            System.out.println("Moved " + c.display() + " from waste to foundation.");
                            checkNoDuplicateCards();
                        } else System.out.println("Cannot move waste top to foundation.");
                    } else if (srcStr.equals("drawn")) {
                        if (drawn == null) { System.out.println("No drawn card."); break; }
                        Card c = drawn;
                        int top = foundations.get(c.suit);
                        if (c.rank == top + 1) {
                            foundations.put(c.suit, top + 1);
                            System.out.println("Moved " + c.display() + " from drawn to foundation.");
                            drawn = null;
                            checkNoDuplicateCards();
                        } else System.out.println("Cannot move drawn card to foundation.");
                    } else {
                        int col = Integer.parseInt(parts[1]) - 1;
                        if (col < 0 || col >= 7) { System.out.println("Invalid column."); break; }
                        Deque<Card> dcol = tableau.get(col);
                        if (dcol.isEmpty()) { System.out.println("Column empty."); break; }
                        if (parts.length >= 3) {
                            int fi = Integer.parseInt(parts[2]) - 1;
                            List<Card> list = new ArrayList<>(dcol);
                            if (fi < 0 || fi >= list.size()) { System.out.println("Invalid index."); break; }
                            List<Card> tail = list.subList(fi, list.size());
                            if (tail.size() == 13) {
                                Suit s = tail.get(0).suit;
                                boolean ok = true;
                                for (int i = 0; i < 13; i++) {
                                    Card cc = tail.get(i);
                                    if (!cc.faceUp || cc.suit != s || cc.rank != i + 1) { ok = false; break; }
                                }
                                if (!ok) { System.out.println("Tail is not a K->A same-suit sequence."); break; }
                                for (int k = 0; k < 13; k++) dcol.removeLast();
                                foundations.put(s, foundations.get(s) + 1);
                                System.out.println("Removed full " + s + " sequence to foundation.");
                                checkNoDuplicateCards();
                            } else {
                                System.out.println("Only full 13-card sequences can be sent from column to foundation with index. To move single top card omit index.");
                            }
                        } else {
                            Card top = dcol.peekLast();
                            int tf = foundations.get(top.suit);
                            if (top.rank == tf + 1) {
                                dcol.removeLast();
                                foundations.put(top.suit, tf + 1);
                                if (!dcol.isEmpty() && !dcol.peekLast().faceUp) dcol.peekLast().faceUp = true;
                                System.out.println("Moved " + top.display() + " from column " + (col + 1) + " to foundation.");
                                checkNoDuplicateCards();
                            } else System.out.println("Top card cannot move to foundation.");
                        }
                    }
                    break;


                case "show":
                    render();
                    break;

                case "quit":
                    System.out.println("Bye!");
                    System.exit(0);
                    break;

                default:
                    System.out.println("Unknown command. Type show to refresh.");
            }
        } catch (NumberFormatException nfe) {
            System.out.println("Number expected in command.");
        } catch (Exception ex) {
            System.err.println("Error processing command: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    // Solver (same approach; uses token snapshots)
    static class GameState {
        final List<List<String>> table;
        final List<String> stock;
        final List<String> waste;
        final Map<Suit,Integer> foundations;
        final String drawn;

        GameState(List<Deque<Card>> tableau, Deque<Card> stockD, Deque<Card> wasteD, Map<Suit,Integer> foundationsMap, Card drawnCard) {
            this.table = new ArrayList<>();
            for (Deque<Card> d : tableau) {
                List<String> col = new ArrayList<>();
                for (Card c : d) col.add(token(c));
                this.table.add(col);
            }
            this.stock = new ArrayList<>();
            for (Card c : stockD) this.stock.add(token(c));
            this.waste = new ArrayList<>();
            for (Card c : wasteD) this.waste.add(token(c));
            this.foundations = new EnumMap<>(Suit.class);
            for (Suit s : Suit.values()) this.foundations.put(s, foundationsMap.getOrDefault(s, 0));
            this.drawn = drawnCard == null ? null : token(drawnCard);
        }

        static String token(Card c) {
            if (c == null) return "n";
            if (!c.faceUp) return "XX";
            return c.shortName();
        }

        String signature() {
            StringBuilder sb = new StringBuilder();
            for (List<String> col : table) {
                sb.append("[");
                for (String t : col) sb.append(t).append(",");
                sb.append("]");
            }
            sb.append("|S:");
            for (String s : stock) sb.append(s).append(",");
            sb.append("|W:");
            for (String w : waste) sb.append(w).append(",");
            sb.append("|D:");
            sb.append(drawn == null ? "n" : drawn).append("|F:");
            for (Suit s : Suit.values()) sb.append(s.name().charAt(0)).append(foundations.getOrDefault(s,0)).append(",");
            return sb.toString();
        }

        boolean isWin() {
            for (Suit s : Suit.values()) if (foundations.getOrDefault(s,0) < 13) return false;
            return true;
        }

        static Card fromToken(String tok) {
            if (tok == null || tok.equals("n")) return null;
            if ("XX".equals(tok)) return new Card(Suit.HEARTS, 0, false, -1);
            char sc = tok.charAt(tok.length() - 1);
            Suit s = Suit.HEARTS;
            switch (sc) {
                case 'H': s = Suit.HEARTS; break;
                case 'D': s = Suit.DIAMONDS; break;
                case 'C': s = Suit.CLUBS; break;
                case 'S': s = Suit.SPADES; break;
            }
            String rstr = tok.substring(0, tok.length() - 1);
            int r;
            if ("A".equals(rstr)) r = 1;
            else if ("J".equals(rstr)) r = 11;
            else if ("Q".equals(rstr)) r = 12;
            else if ("K".equals(rstr)) r = 13;
            else r = Integer.parseInt(rstr);
            return new Card(s, r, true, -1);
        }

        static List<Deque<Card>> deepCopyTable(List<Deque<Card>> tbl) {
            List<Deque<Card>> ct = new ArrayList<>();
            for (Deque<Card> col : tbl) {
                Deque<Card> dq = new ArrayDeque<>();
                for (Card c : col) dq.addLast(new Card(c.suit, c.rank, c.faceUp, -1));
                ct.add(dq);
            }
            return ct;
        }

        static Deque<Card> deepCopyDeque(Deque<Card> d) {
            Deque<Card> dq = new ArrayDeque<>();
            for (Card c : d) dq.addLast(new Card(c.suit, c.rank, c.faceUp, -1));
            return dq;
        }

        List<GameState> legalNextStatesSortedByHeuristic() {
            List<GameState> out = new ArrayList<>();

            List<Deque<Card>> t = new ArrayList<>();
            for (List<String> col : table) {
                Deque<Card> dq = new ArrayDeque<>();
                for (String tok : col) dq.addLast(fromToken(tok));
                t.add(dq);
            }
            Deque<Card> st = new ArrayDeque<>();
            for (String tok : stock) st.addLast(fromToken(tok));
            Deque<Card> w = new ArrayDeque<>();
            for (String tok : waste) w.addLast(fromToken(tok));
            Card dr = drawn == null ? null : fromToken(drawn);

            // foundation single-card moves (columns)
            for (int col = 0; col < 7; col++) {
                Deque<Card> dq = t.get(col);
                if (!dq.isEmpty()) {
                    Card top = dq.peekLast();
                    if (top.faceUp && top.rank > 0) {
                        int tf = foundations.getOrDefault(top.suit, 0);
                        if (top.rank == tf + 1) {
                            List<Deque<Card>> ct = deepCopyTable(t);
                            ct.get(col).removeLast();
                            if (!ct.get(col).isEmpty() && !ct.get(col).peekLast().faceUp) ct.get(col).peekLast().faceUp = true;
                            Deque<Card> nst = deepCopyDeque(st);
                            Deque<Card> nw = deepCopyDeque(w);
                            Card ndr = dr == null ? null : new Card(dr.suit, dr.rank, dr.faceUp, -1);
                            Map<Suit,Integer> nf = new EnumMap<>(Suit.class);
                            for (Suit s : Suit.values()) nf.put(s, foundations.getOrDefault(s,0));
                            nf.put(top.suit, nf.get(top.suit) + 1);
                            out.add(new GameState(ct, nst, nw, nf, ndr));
                        }
                    }
                }
            }

            // foundation from waste
            if (!w.isEmpty()) {
                Card c = w.peekLast();
                if (c.faceUp && c.rank > 0) {
                    int tf = foundations.getOrDefault(c.suit, 0);
                    if (c.rank == tf + 1) {
                        List<Deque<Card>> ct = deepCopyTable(t);
                        Deque<Card> nst = deepCopyDeque(st);
                        Deque<Card> nw = deepCopyDeque(w);
                        nw.removeLast();
                        Card ndr = dr == null ? null : new Card(dr.suit, dr.rank, dr.faceUp, -1);
                        Map<Suit,Integer> nf = new EnumMap<>(Suit.class);
                        for (Suit s : Suit.values()) nf.put(s, foundations.getOrDefault(s,0));
                        nf.put(c.suit, nf.get(c.suit) + 1);
                        out.add(new GameState(ct, nst, nw, nf, ndr));
                    }
                }
            }

            // foundation from drawn
            if (dr != null) {
                int tf = foundations.getOrDefault(dr.suit, 0);
                if (dr.rank == tf + 1) {
                    List<Deque<Card>> ct = deepCopyTable(t);
                    Deque<Card> nst = deepCopyDeque(st);
                    Deque<Card> nw = deepCopyDeque(w);
                    Map<Suit,Integer> nf = new EnumMap<>(Suit.class);
                    for (Suit s : Suit.values()) nf.put(s, foundations.getOrDefault(s,0));
                    nf.put(dr.suit, nf.get(dr.suit) + 1);
                    out.add(new GameState(ct, nst, nw, nf, null));
                }
            }

            // move sequences between columns (limited)
            for (int from = 0; from < 7; from++) {
                Deque<Card> srcCol = t.get(from);
                if (srcCol.isEmpty()) continue;
                List<Card> listSrc = new ArrayList<>(srcCol);
                int firstFaceUp = -1;
                for (int i = 0; i < listSrc.size(); i++) if (listSrc.get(i).faceUp) { firstFaceUp = i; break; }
                if (firstFaceUp == -1) continue;
                for (int start = firstFaceUp; start < listSrc.size(); start++) {
                    List<Card> seq = new ArrayList<>(listSrc.subList(start, listSrc.size()));
                    if (!validSequenceStatic(seq)) break;
                    if (seq.size() > 6) break;
                    Card bottom = seq.get(0);
                    for (int to = 0; to < 7; to++) {
                        if (to == from) continue;
                        Deque<Card> dstCol = t.get(to);
                        boolean canPlace;
                        if (dstCol.isEmpty()) canPlace = true;
                        else {
                            Card top = dstCol.peekLast();
                            canPlace = top.faceUp && top.rank == bottom.rank + 1 && (isRed(top.suit) != isRed(bottom.suit));
                        }
                        if (canPlace) {
                            List<Deque<Card>> ct = deepCopyTable(t);
                            List<Card> original = new ArrayList<>(ct.get(from));
                            List<Card> before = new ArrayList<>(original.subList(0, start));
                            Deque<Card> newSrc = new ArrayDeque<>(before);
                            ct.set(from, newSrc);
                            for (Card c : seq) ct.get(to).addLast(new Card(c.suit, c.rank, c.faceUp, -1));
                            if (!ct.get(from).isEmpty() && !ct.get(from).peekLast().faceUp) ct.get(from).peekLast().faceUp = true;
                            Deque<Card> nst = deepCopyDeque(st);
                            Deque<Card> nw = deepCopyDeque(w);
                            Card ndr = dr == null ? null : new Card(dr.suit, dr.rank, dr.faceUp, -1);
                            Map<Suit,Integer> nf = new EnumMap<>(Suit.class);
                            for (Suit s : Suit.values()) nf.put(s, foundations.getOrDefault(s,0));
                            out.add(new GameState(ct, nst, nw, nf, ndr));
                        }
                    }
                }
            }

            // draw from stock -> drawn
            if (dr == null && !st.isEmpty()) {
                List<Deque<Card>> ct = deepCopyTable(t);
                Deque<Card> nst = deepCopyDeque(st);
                Card drawnCard = null;
                if (!nst.isEmpty()) {
                    Card last = nst.removeLast();
                    drawnCard = new Card(last.suit, last.rank, true, -1);
                }
                Deque<Card> nw = deepCopyDeque(w);
                Map<Suit,Integer> nf = new EnumMap<>(Suit.class);
                for (Suit s : Suit.values()) nf.put(s, foundations.getOrDefault(s,0));
                out.add(new GameState(ct, nst, nw, nf, drawnCard));
            }

            return out;
        }
    }

    boolean runSolver(GameState start, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        Deque<GameState> stack = new ArrayDeque<>();
        Set<Integer> seen = new HashSet<>();
        stack.push(start);
        int nodes = 0;
        while (!stack.isEmpty() && System.currentTimeMillis() < deadline) {
            GameState s = stack.pop();
            nodes++;
            if (s.isWin()) return true;
            int h = s.signature().hashCode();
            if (!seen.add(h)) continue;
            List<GameState> nexts = s.legalNextStatesSortedByHeuristic();
            for (GameState ns : nexts) stack.push(ns);
        }
        return false;
    }

    // Console loop
    void startConsole() {
        Scanner sc = new Scanner(System.in);
        render();
        while (true) {
            System.out.print("> ");
            String line;
            try {
                line = sc.nextLine();
            } catch (NoSuchElementException nse) {
                System.out.println("Input closed. Exiting.");
                return;
            }
            processCommand(line);
        }
    }

    public static void main(String[] args) {
        SpiderConsole game = new SpiderConsole();
        game.init();
        game.startConsole();
    }
}