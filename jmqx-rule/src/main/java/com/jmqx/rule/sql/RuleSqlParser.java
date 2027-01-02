/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jmqx.rule.sql;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight hand-written recursive-descent SQL compiler (zero heavy third-party parser dependencies).
 * Supports SQL rule syntax: {@code SELECT <items> FROM "<topicFilter>" [, ...] [WHERE <expr>]}.
 */
public final class RuleSqlParser {
    private RuleSqlParser() {
    }

    public static CompiledRuleSql parse(String sql) {
        if (sql == null || sql.isBlank()) {
            throw new RuleSqlException("SQL must not be blank", 0);
        }
        List<Token> tokens = tokenize(sql);
        Parser parser = new Parser(tokens);
        return parser.parseRule(sql);
    }

    private enum TokenType {
        IDENT, STRING, NUMBER, SYMBOL, EOF
    }

    private record Token(TokenType type, String text, int pos) {
        boolean isKeyword(String kw) {
            return type == TokenType.IDENT && kw.equalsIgnoreCase(text);
        }

        boolean isSymbol(String sym) {
            return type == TokenType.SYMBOL && sym.equals(text);
        }
    }

    private static List<Token> tokenize(String sql) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int len = sql.length();
        while (i < len) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '\'' || c == '"') {
                int start = i;
                char quote = c;
                i++;
                StringBuilder sb = new StringBuilder();
                boolean closed = false;
                while (i < len) {
                    char ch = sql.charAt(i++);
                    if (ch == '\\' && i < len) {
                        sb.append(sql.charAt(i++));
                    } else if (ch == quote) {
                        closed = true;
                        break;
                    } else {
                        sb.append(ch);
                    }
                }
                if (!closed) {
                    throw new RuleSqlException("Unterminated string literal", start);
                }
                tokens.add(new Token(TokenType.STRING, sb.toString(), start));
                continue;
            }
            if (Character.isDigit(c)) {
                int start = i;
                while (i < len && (Character.isDigit(sql.charAt(i)) || sql.charAt(i) == '.')) {
                    i++;
                }
                tokens.add(new Token(TokenType.NUMBER, sql.substring(start, i), start));
                continue;
            }
            if (Character.isLetter(c) || c == '_' || c == '$') {
                int start = i;
                while (i < len) {
                    char ch = sql.charAt(i);
                    if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '.' || ch == '$') {
                        i++;
                    } else {
                        break;
                    }
                }
                tokens.add(new Token(TokenType.IDENT, sql.substring(start, i), start));
                continue;
            }
            if (i + 1 < len) {
                String two = sql.substring(i, i + 2);
                if ("!=".equals(two) || "<>".equals(two) || ">=".equals(two) || "<=".equals(two)) {
                    tokens.add(new Token(TokenType.SYMBOL, two, i));
                    i += 2;
                    continue;
                }
            }
            if ("(),*+-/=<>".indexOf(c) >= 0) {
                tokens.add(new Token(TokenType.SYMBOL, String.valueOf(c), i));
                i++;
                continue;
            }
            throw new RuleSqlException("Unexpected character: " + c, i);
        }
        tokens.add(new Token(TokenType.EOF, "", len));
        return tokens;
    }

    private static final class Parser {
        /** Nesting levels (parentheses, NOT, unary minus, function arguments) allowed in one expression. */
        private static final int MAX_DEPTH = 256;
        private final List<Token> tokens;
        private int index = 0;
        private int depth = 0;

        private Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        private CompiledRuleSql parseRule(String rawSql) {
            expectKeyword("SELECT");
            List<SelectItem> items = parseSelectItems();
            expectKeyword("FROM");
            List<String> topics = parseTopicFilters();
            SqlExpr where = null;
            if (matchKeyword("WHERE")) {
                where = parseOr();
            }
            if (peek().type() != TokenType.EOF) {
                throw new RuleSqlException("Unexpected token: " + peek().text(), peek().pos());
            }
            return new CompiledRuleSql(rawSql, List.copyOf(items), List.copyOf(topics), where);
        }

        private List<SelectItem> parseSelectItems() {
            List<SelectItem> items = new ArrayList<>();
            do {
                if (matchSymbol("*")) {
                    items.add(SelectItem.star());
                } else {
                    SqlExpr expr = parseOr();
                    String alias = null;
                    if (matchKeyword("AS")) {
                        Token aliasTok = expectIdent();
                        alias = aliasTok.text();
                    } else if (expr instanceof SqlExpr.FieldExpr field) {
                        int dot = field.path().lastIndexOf('.');
                        alias = dot >= 0 ? field.path().substring(dot + 1) : field.path();
                    } else {
                        alias = "col_" + items.size();
                    }
                    items.add(new SelectItem(expr, alias, false));
                }
            } while (matchSymbol(","));
            return items;
        }

        private List<String> parseTopicFilters() {
            List<String> filters = new ArrayList<>();
            do {
                Token tok = peek();
                if (tok.type() == TokenType.STRING || tok.type() == TokenType.IDENT) {
                    advance();
                    filters.add(tok.text());
                } else {
                    throw new RuleSqlException("Expected topic filter string", tok.pos());
                }
            } while (matchSymbol(","));
            return filters;
        }

        private SqlExpr parseOr() {
            enter();
            try {
                SqlExpr left = parseAnd();
                while (matchKeyword("OR")) {
                    left = new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.OR, left, parseAnd());
                }
                return left;
            } finally {
                depth--;
            }
        }

        /** Guards the recursive-descent stack: a deeply nested rule is refused, not a StackOverflowError. */
        private void enter() {
            if (++depth > MAX_DEPTH) {
                throw new RuleSqlException("Expression nested too deeply (max " + MAX_DEPTH + " levels)", peek().pos());
            }
        }

        private SqlExpr parseAnd() {
            SqlExpr left = parseNot();
            while (matchKeyword("AND")) {
                left = new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.AND, left, parseNot());
            }
            return left;
        }

        private SqlExpr parseNot() {
            if (!matchKeyword("NOT")) {
                return parseComparison();
            }
            enter();
            try {
                return new SqlExpr.UnaryNotExpr(parseNot());
            } finally {
                depth--;
            }
        }

        private SqlExpr parseComparison() {
            SqlExpr left = parseAdditive();
            if (matchKeyword("IS")) {
                boolean negated = matchKeyword("NOT");
                expectKeyword("NULL");
                return new SqlExpr.IsNullExpr(left, negated);
            }
            if (matchKeyword("NOT")) {
                if (matchKeyword("IN")) {
                    return new SqlExpr.InExpr(left, parseExprList(), true);
                }
                if (matchKeyword("LIKE")) {
                    return new SqlExpr.UnaryNotExpr(new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.LIKE, left, parseAdditive()));
                }
                throw new RuleSqlException("Expected IN or LIKE after NOT", peek().pos());
            }
            if (matchKeyword("IN")) {
                return new SqlExpr.InExpr(left, parseExprList(), false);
            }
            if (matchKeyword("LIKE")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.LIKE, left, parseAdditive());
            }
            if (matchSymbol("=")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.EQ, left, parseAdditive());
            }
            if (matchSymbol("!=") || matchSymbol("<>")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.NEQ, left, parseAdditive());
            }
            if (matchSymbol(">")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.GT, left, parseAdditive());
            }
            if (matchSymbol(">=")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.GTE, left, parseAdditive());
            }
            if (matchSymbol("<")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.LT, left, parseAdditive());
            }
            if (matchSymbol("<=")) {
                return new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.LTE, left, parseAdditive());
            }
            return left;
        }

        private List<SqlExpr> parseExprList() {
            expectSymbol("(");
            List<SqlExpr> list = new ArrayList<>();
            if (!peek().isSymbol(")")) {
                do {
                    list.add(parseOr());
                } while (matchSymbol(","));
            }
            expectSymbol(")");
            return list;
        }

        private SqlExpr parseAdditive() {
            SqlExpr left = parseMultiplicative();
            while (true) {
                if (matchSymbol("+")) {
                    left = new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.ADD, left, parseMultiplicative());
                } else if (matchSymbol("-")) {
                    left = new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.SUB, left, parseMultiplicative());
                } else {
                    break;
                }
            }
            return left;
        }

        private SqlExpr parseMultiplicative() {
            SqlExpr left = parseUnary();
            while (true) {
                if (matchSymbol("*")) {
                    left = new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.MUL, left, parseUnary());
                } else if (matchSymbol("/")) {
                    left = new SqlExpr.BinaryExpr(SqlExpr.BinaryOp.DIV, left, parseUnary());
                } else {
                    break;
                }
            }
            return left;
        }

        private SqlExpr parseUnary() {
            if (!matchSymbol("-")) {
                return parsePrimary();
            }
            enter();
            try {
                return new SqlExpr.UnaryNegExpr(parseUnary());
            } finally {
                depth--;
            }
        }

        private SqlExpr parsePrimary() {
            Token tok = peek();
            if (matchSymbol("(")) {
                SqlExpr inner = parseOr();
                expectSymbol(")");
                return inner;
            }
            if (tok.type() == TokenType.STRING) {
                advance();
                return new SqlExpr.LiteralExpr(tok.text());
            }
            if (tok.type() == TokenType.NUMBER) {
                advance();
                if (tok.text().indexOf('.') >= 0) {
                    return new SqlExpr.LiteralExpr(Double.parseDouble(tok.text()));
                }
                return new SqlExpr.LiteralExpr(Long.parseLong(tok.text()));
            }
            if (tok.isKeyword("TRUE")) {
                advance();
                return new SqlExpr.LiteralExpr(Boolean.TRUE);
            }
            if (tok.isKeyword("FALSE")) {
                advance();
                return new SqlExpr.LiteralExpr(Boolean.FALSE);
            }
            if (tok.isKeyword("NULL")) {
                advance();
                return new SqlExpr.LiteralExpr(null);
            }
            if (tok.type() == TokenType.IDENT) {
                advance();
                if (matchSymbol("(")) {
                    List<SqlExpr> args = new ArrayList<>();
                    if (!peek().isSymbol(")")) {
                        do {
                            args.add(parseOr());
                        } while (matchSymbol(","));
                    }
                    expectSymbol(")");
                    return new SqlExpr.FunctionCallExpr(tok.text().toLowerCase(Locale.ROOT), args);
                }
                return new SqlExpr.FieldExpr(tok.text());
            }
            throw new RuleSqlException("Unexpected token: " + tok.text(), tok.pos());
        }

        private Token peek() {
            return tokens.get(index);
        }

        private Token advance() {
            return tokens.get(index++);
        }

        private boolean matchKeyword(String kw) {
            if (peek().isKeyword(kw)) {
                advance();
                return true;
            }
            return false;
        }

        private void expectKeyword(String kw) {
            if (!matchKeyword(kw)) {
                throw new RuleSqlException("Expected keyword " + kw + ", got: " + peek().text(), peek().pos());
            }
        }

        private boolean matchSymbol(String sym) {
            if (peek().isSymbol(sym)) {
                advance();
                return true;
            }
            return false;
        }

        private void expectSymbol(String sym) {
            if (!matchSymbol(sym)) {
                throw new RuleSqlException("Expected symbol '" + sym + "', got: " + peek().text(), peek().pos());
            }
        }

        private Token expectIdent() {
            Token tok = peek();
            if (tok.type() != TokenType.IDENT) {
                throw new RuleSqlException("Expected identifier, got: " + tok.text(), tok.pos());
            }
            return advance();
        }
    }
}
