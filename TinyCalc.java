import java.util.*;

/**
 * TinyCalc — Compiler Front-End (single file, fully functional)
 * =============================================================
 *
 * Grammar:
 *   program    → statement*
 *   statement  → IDENT ':=' expr ';'
 *              | 'print' expr ';'
 *              | 'read'  IDENT ';'
 *   expr       → term   ( ('+' | '-') term   )*
 *   term       → factor ( ('*' | '/') factor )*
 *   factor     → NUMBER | IDENT | '(' expr ')' | '-' factor
 */
public class TinyCalc {

    // ═══════════════════════════════════════════════════════
    //  1. TOKENS
    // ═══════════════════════════════════════════════════════

    enum TT { NUMBER, IDENT, PLUS, MINUS, STAR, SLASH, ASSIGN, LPAREN, RPAREN, SEMI, PRINT, READ, EOF }

    static class Token {
        TT type; String val; int line, col;
        Token(TT t, String v, int l, int c) { type=t; val=v; line=l; col=c; }
        public String toString() { return type + "('" + val + "' L" + line + ":C" + col + ")"; }
    }

    // ═══════════════════════════════════════════════════════
    //  2. LEXER
    // ═══════════════════════════════════════════════════════

    static class Lexer {
        private final String src;
        private int pos = 0, line = 1, col = 1;

        // keyword table
        private static final Map<String, TT> KW = new HashMap<>();
        static { KW.put("print", TT.PRINT); KW.put("read", TT.READ); }

        Lexer(String src) { this.src = src; }

        private char cur()  { return pos < src.length() ? src.charAt(pos) : '\0'; }
        private char adv()  {
            char c = src.charAt(pos++);
            if (c == '\n') { line++; col = 1; } else col++;
            return c;
        }

        private void skipWS() {
            while (pos < src.length()) {
                if (cur() == '#') while (pos < src.length() && cur() != '\n') adv(); // comment
                else if (" \t\r\n".indexOf(cur()) >= 0) adv();
                else break;
            }
        }

        List<Token> tokenize() {
            List<Token> out = new ArrayList<>();
            while (true) {
                skipWS();
                if (pos >= src.length()) { out.add(new Token(TT.EOF, "", line, col)); break; }

                int sl = line, sc = col;
                char c = cur();

                if (Character.isDigit(c)) {
                    StringBuilder sb = new StringBuilder();
                    while (pos < src.length() && Character.isDigit(cur())) sb.append(adv());
                    out.add(new Token(TT.NUMBER, sb.toString(), sl, sc));

                } else if (Character.isLetter(c) || c == '_') {
                    StringBuilder sb = new StringBuilder();
                    while (pos < src.length() && (Character.isLetterOrDigit(cur()) || cur()=='_')) sb.append(adv());
                    String word = sb.toString();
                    out.add(new Token(KW.getOrDefault(word, TT.IDENT), word, sl, sc));

                } else if (c == ':') {
                    adv();
                    if (cur() != '=') error("Expected ':=' but got lone ':'", sl, sc);
                    adv();
                    out.add(new Token(TT.ASSIGN, ":=", sl, sc));

                } else {
                    adv();
                    switch (c) {
                        case '+': out.add(new Token(TT.PLUS,   "+", sl, sc)); break;
                        case '-': out.add(new Token(TT.MINUS,  "-", sl, sc)); break;
                        case '*': out.add(new Token(TT.STAR,   "*", sl, sc)); break;
                        case '/': out.add(new Token(TT.SLASH,  "/", sl, sc)); break;
                        case '(': out.add(new Token(TT.LPAREN, "(", sl, sc)); break;
                        case ')': out.add(new Token(TT.RPAREN, ")", sl, sc)); break;
                        case ';': out.add(new Token(TT.SEMI,   ";", sl, sc)); break;
                        default: error("Unknown character '" + c + "'", sl, sc);
                    }
                }
            }
            return out;
        }

        private void error(String msg, int l, int c) {
            throw new RuntimeException("LEXER ERROR  line " + l + ", col " + c + " → " + msg);
        }
    }

    // ═══════════════════════════════════════════════════════
    //  3. AST NODES  (simple inner classes)
    // ═══════════════════════════════════════════════════════

    // Base node — every node can print itself as an indented tree
    abstract static class Node {
        abstract String tree(String pad);
        public String toString() { return tree(""); }
    }

    // program: list of statements
    static class Program extends Node {
        List<Node> stmts;
        Program(List<Node> s) { stmts = s; }
        String tree(String pad) {
            StringBuilder sb = new StringBuilder(pad + "Program\n");
            for (Node s : stmts) sb.append(s.tree(pad + "  "));
            return sb.toString();
        }
    }

    // x := expr
    static class Assign extends Node {
        String name; Node val;
        Assign(String n, Node v) { name = n; val = v; }
        String tree(String pad) { return pad + "Assign [" + name + "]\n" + val.tree(pad + "  "); }
    }

    // print expr
    static class Print extends Node {
        Node expr;
        Print(Node e) { expr = e; }
        String tree(String pad) { return pad + "Print\n" + expr.tree(pad + "  "); }
    }

    // read x
    static class Read extends Node {
        String name;
        Read(String n) { name = n; }
        String tree(String pad) { return pad + "Read [" + name + "]\n"; }
    }

    // left OP right
    static class BinOp extends Node {
        String op; Node left, right;
        BinOp(String op, Node l, Node r) { this.op=op; left=l; right=r; }
        String tree(String pad) {
            return pad + "BinOp [" + op + "]\n" + left.tree(pad+"  ") + right.tree(pad+"  ");
        }
    }

    // -expr
    static class Negate extends Node {
        Node expr;
        Negate(Node e) { expr = e; }
        String tree(String pad) { return pad + "Negate\n" + expr.tree(pad + "  "); }
    }

    // integer literal
    static class Num extends Node {
        int val;
        Num(int v) { val = v; }
        String tree(String pad) { return pad + "Num [" + val + "]\n"; }
    }

    // variable reference
    static class Var extends Node {
        String name;
        Var(String n) { name = n; }
        String tree(String pad) { return pad + "Var [" + name + "]\n"; }
    }

    // ═══════════════════════════════════════════════════════
    //  4. PARSER  (recursive descent)
    // ═══════════════════════════════════════════════════════

    static class Parser {
        private final List<Token> tokens;
        private int pos = 0;

        Parser(List<Token> tokens) { this.tokens = tokens; }

        private Token cur()  { return tokens.get(pos); }
        private Token adv()  { Token t = tokens.get(pos); if (t.type != TT.EOF) pos++; return t; }
        private boolean is(TT t) { return cur().type == t; }

        private Token expect(TT t) {
            if (!is(t)) error("Expected " + t + " but got '" + cur().val + "'");
            return adv();
        }

        private void error(String msg) {
            throw new RuntimeException("PARSE ERROR  line " + cur().line + ", col " + cur().col + " → " + msg);
        }

        // program → statement*
        Program parse() {
            List<Node> stmts = new ArrayList<>();
            while (!is(TT.EOF)) stmts.add(stmt());
            return new Program(stmts);
        }

        // statement → assign | print | read
        Node stmt() {
            if (is(TT.IDENT))  return assign();
            if (is(TT.PRINT))  return print();
            if (is(TT.READ))   return read();
            error("Expected a statement, got '" + cur().val + "'");
            return null;
        }

        // IDENT ':=' expr ';'
        Node assign() {
            String name = expect(TT.IDENT).val;
            expect(TT.ASSIGN);
            Node val = expr();
            expect(TT.SEMI);
            return new Assign(name, val);
        }

        // 'print' expr ';'
        Node print() {
            expect(TT.PRINT);
            Node e = expr();
            expect(TT.SEMI);
            return new Print(e);
        }

        // 'read' IDENT ';'
        Node read() {
            expect(TT.READ);
            String name = expect(TT.IDENT).val;
            expect(TT.SEMI);
            return new Read(name);
        }

        // expr → term (('+' | '-') term)*
        Node expr() {
            Node left = term();
            while (is(TT.PLUS) || is(TT.MINUS)) {
                String op = adv().val;
                left = new BinOp(op, left, term());
            }
            return left;
        }

        // term → factor (('*' | '/') factor)*
        Node term() {
            Node left = factor();
            while (is(TT.STAR) || is(TT.SLASH)) {
                String op = adv().val;
                left = new BinOp(op, left, factor());
            }
            return left;
        }

        // factor → NUMBER | IDENT | '(' expr ')' | '-' factor
        Node factor() {
            if (is(TT.NUMBER)) return new Num(Integer.parseInt(adv().val));
            if (is(TT.IDENT))  return new Var(adv().val);
            if (is(TT.LPAREN)) { adv(); Node e = expr(); expect(TT.RPAREN); return e; }
            if (is(TT.MINUS))  { adv(); return new Negate(factor()); }
            error("Expected number, variable, or '(' — got '" + cur().val + "'");
            return null;
        }
    }

    // ═══════════════════════════════════════════════════════
    //  5. MAIN — compile a source string and print results
    // ═══════════════════════════════════════════════════════

    static void run(String label, String source) {
        System.out.println("─".repeat(50));
        System.out.println("▶ " + label);
        System.out.println("  " + source.trim().replace("\n", "\n  "));
        System.out.println();
        try {
            List<Token> tokens = new Lexer(source).tokenize();
            System.out.println("  Tokens: " + tokens);
            System.out.println();
            Program ast = new Parser(tokens).parse();
            System.out.println("  AST:\n" + ast.tree("    "));
        } catch (RuntimeException e) {
            System.out.println("  *** " + e.getMessage() + "\n");
        }
    }

    public static void main(String[] args) {
        System.out.println("\n===  TinyCalc Compiler  ===\n");

        // ── Valid ──────────────────────────────────────────
        run("Basic assignment + print",
            "x := 10;\ny := x + 5;\nprint y;");

        run("Precedence: * before +",
            "a := 2 + 3 * 4;\nprint a;");

        run("Parentheses override precedence",
            "b := (2 + 3) * 4;\nprint b;");

        run("Unary minus",
            "c := -5;\nprint c;");

        run("Read + compute",
            "read n;\nresult := (n + 3) * 2;\nprint result;");

        run("Comment ignored",
            "# this is ignored\nx := 7;\nprint x;");

        // ── Invalid ────────────────────────────────────────
        run("INVALID: '=' instead of ':='",   "x = 5;");
        run("INVALID: missing expression",     "print ;");
        run("INVALID: missing operand",        "y := 3 + ;");
        run("INVALID: unclosed parenthesis",   "x := (2 + 3;");
        run("INVALID: unknown character",      "x := 5 @ 2;");
        run("INVALID: missing semicolon",      "x := 5\nprint x;");
    }
}
