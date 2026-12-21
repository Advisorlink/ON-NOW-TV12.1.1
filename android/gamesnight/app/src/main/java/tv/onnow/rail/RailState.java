package tv.onnow.rail;
final class RailState {
    static final int COUNT = 9;
    private int selected = 0;
    private boolean browsing;
    static int index(int value) { return (value % COUNT + COUNT) % COUNT; }
    int selected() { return selected; }
    boolean browsing() { return browsing; }
    boolean move(int steps) {
        if (browsing || steps == 0) return false;
        selected = index(selected + steps);
        return true;
    }
    void select(int id) { selected = index(id); }
    void open() { browsing = true; }
    boolean back() {
        if (!browsing) return false;
        browsing = false; return true;
    }
}
