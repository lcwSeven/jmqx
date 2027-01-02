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

import com.jmqx.rule.RuleEvalContext;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Compiled, reflection-free SQL expression AST node.
 */
public sealed interface SqlExpr {
    /** Upper bound of compiled regexes kept around; the patterns of a rule are almost always constants. */
    int MAX_CACHED_PATTERNS = 1024;
    ConcurrentMap<String, Pattern> PATTERN_CACHE = new ConcurrentHashMap<>();

    Object eval(RuleEvalContext ctx);

    /**
     * Compiled regex from the cache. Evaluation runs on the I/O thread per message, so the
     * {@link Pattern#compile} cost must be paid once per pattern instead of once per message.
     */
    static Pattern compiledPattern(String regex, int flags) {
        String key = flags + ":" + regex;
        Pattern pattern = PATTERN_CACHE.get(key);
        if (pattern == null) {
            pattern = Pattern.compile(regex, flags);
            if (PATTERN_CACHE.size() >= MAX_CACHED_PATTERNS) {
                // Patterns built from message content would otherwise evict the rule's own constants.
                PATTERN_CACHE.clear();
            }
            PATTERN_CACHE.put(key, pattern);
        }
        return pattern;
    }

    /** {@code false} for a null operand or a malformed pattern instead of failing the whole rule. */
    static boolean regexFind(Object text, Object regex) {
        if (text == null || regex == null) {
            return false;
        }
        try {
            return compiledPattern(regex.toString(), 0).matcher(text.toString()).find();
        } catch (PatternSyntaxException malformed) {
            return false;
        }
    }

    default boolean evalBool(RuleEvalContext ctx) {
        return toBoolean(eval(ctx));
    }

    record LiteralExpr(Object value) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            return value;
        }
    }

    record FieldExpr(String path) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            return ctx.resolveField(path);
        }
    }

    record UnaryNotExpr(SqlExpr operand) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            return !toBoolean(operand.eval(ctx));
        }
    }

    record UnaryNegExpr(SqlExpr operand) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            Object val = operand.eval(ctx);
            if (val instanceof Long l) {
                return -l;
            }
            if (val instanceof Integer i) {
                return -i.longValue();
            }
            Double d = toDouble(val);
            return d == null ? null : -d;
        }
    }

    record IsNullExpr(SqlExpr operand, boolean negated) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            boolean isNull = operand.eval(ctx) == null;
            return negated ? !isNull : isNull;
        }
    }

    record InExpr(SqlExpr operand, List<SqlExpr> candidates, boolean negated) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            Object left = operand.eval(ctx);
            boolean found = false;
            for (SqlExpr candidate : candidates) {
                if (sqlEquals(left, candidate.eval(ctx))) {
                    found = true;
                    break;
                }
            }
            return negated ? !found : found;
        }
    }

    enum BinaryOp {
        ADD, SUB, MUL, DIV,
        EQ, NEQ, GT, GTE, LT, LTE,
        AND, OR, LIKE
    }

    record BinaryExpr(BinaryOp op, SqlExpr left, SqlExpr right) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            if (op == BinaryOp.AND) {
                return toBoolean(left.eval(ctx)) && toBoolean(right.eval(ctx));
            }
            if (op == BinaryOp.OR) {
                return toBoolean(left.eval(ctx)) || toBoolean(right.eval(ctx));
            }
            Object lv = left.eval(ctx);
            Object rv = right.eval(ctx);
            return switch (op) {
                case EQ -> sqlEquals(lv, rv);
                case NEQ -> !sqlEquals(lv, rv);
                case GT -> compare(lv, rv) > 0;
                case GTE -> compare(lv, rv) >= 0;
                case LT -> compare(lv, rv) < 0;
                case LTE -> compare(lv, rv) <= 0;
                case LIKE -> likeMatch(lv, rv);
                case ADD -> numericAdd(lv, rv);
                case SUB -> numericOp(lv, rv, '-');
                case MUL -> numericOp(lv, rv, '*');
                case DIV -> numericOp(lv, rv, '/');
                case AND, OR -> false;
            };
        }
    }

    record FunctionCallExpr(String name, List<SqlExpr> args) implements SqlExpr {
        @Override
        public Object eval(RuleEvalContext ctx) {
            return switch (name) {
                case "upper" -> {
                    Object v = firstArg(ctx);
                    yield v == null ? null : v.toString().toUpperCase(Locale.ROOT);
                }
                case "lower" -> {
                    Object v = firstArg(ctx);
                    yield v == null ? null : v.toString().toLowerCase(Locale.ROOT);
                }
                case "trim" -> {
                    Object v = firstArg(ctx);
                    yield v == null ? null : v.toString().trim();
                }
                case "strlen" -> {
                    Object v = firstArg(ctx);
                    yield v == null ? 0L : (long) v.toString().length();
                }
                case "coalesce" -> {
                    for (SqlExpr arg : args) {
                        Object v = arg.eval(ctx);
                        if (v != null) {
                            yield v;
                        }
                    }
                    yield null;
                }
                case "abs" -> {
                    Double d = toDouble(firstArg(ctx));
                    yield d == null ? null : Math.abs(d);
                }
                case "round" -> {
                    Double d = toDouble(firstArg(ctx));
                    if (d == null) {
                        yield null;
                    }
                    if (args.size() >= 2) {
                        Double digits = toDouble(args.get(1).eval(ctx));
                        int scale = digits == null ? 0 : Math.max(0, digits.intValue());
                        double factor = Math.pow(10, scale);
                        yield Math.round(d * factor) / factor;
                    }
                    yield Math.round(d);
                }
                case "concat" -> {
                    StringBuilder sb = new StringBuilder();
                    for (SqlExpr arg : args) {
                        Object v = arg.eval(ctx);
                        if (v != null) {
                            sb.append(v);
                        }
                    }
                    yield sb.toString();
                }
                case "regex_match" -> {
                    if (args.size() < 2) {
                        yield false;
                    }
                    yield regexFind(args.get(0).eval(ctx), args.get(1).eval(ctx));
                }
                case "json_encode" -> {
                    Object v = firstArg(ctx);
                    if (v == null) {
                        yield null;
                    }
                    try {
                        yield RuleEvalContext.OBJECT_MAPPER.writeValueAsString(v);
                    } catch (Exception ignored) {
                        yield null;
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported SQL function: " + name);
            };
        }

        private Object firstArg(RuleEvalContext ctx) {
            return args.isEmpty() ? null : args.get(0).eval(ctx);
        }
    }

    static boolean toBoolean(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.doubleValue() != 0.0;
        }
        if (value instanceof String s) {
            return !s.isEmpty() && !"false".equalsIgnoreCase(s) && !"0".equals(s);
        }
        return true;
    }

    static Double toDouble(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    static boolean sqlEquals(Object a, Object b) {
        if (a == null || b == null) {
            return a == b;
        }
        if (a instanceof Number && b instanceof Number) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue()) == 0;
        }
        return Objects.equals(a, b) || a.toString().equals(b.toString());
    }

    static int compare(Object a, Object b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return -1;
        }
        if (b == null) {
            return 1;
        }
        Double da = toDouble(a);
        Double db = toDouble(b);
        if (da != null && db != null) {
            return Double.compare(da, db);
        }
        return a.toString().compareTo(b.toString());
    }

    static boolean likeMatch(Object text, Object pattern) {
        if (text == null || pattern == null) {
            return false;
        }
        String p = pattern.toString();
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '%') {
                regex.append(".*");
            } else if (c == '_') {
                regex.append('.');
            } else if ("\\.^$|?*+()[]{}".indexOf(c) >= 0) {
                regex.append('\\').append(c);
            } else {
                regex.append(c);
            }
        }
        regex.append('$');
        return compiledPattern(regex.toString(), Pattern.DOTALL).matcher(text.toString()).matches();
    }

    private static Object numericAdd(Object a, Object b) {
        if (a instanceof String || b instanceof String) {
            return (a == null ? "" : a.toString()) + (b == null ? "" : b.toString());
        }
        return numericOp(a, b, '+');
    }

    private static Object numericOp(Object a, Object b, char op) {
        Double da = toDouble(a);
        Double db = toDouble(b);
        if (da == null || db == null) {
            return null;
        }
        if (op == '/' && db == 0.0) {
            return null;
        }
        return switch (op) {
            case '+' -> da + db;
            case '-' -> da - db;
            case '*' -> da * db;
            case '/' -> da / db;
            default -> null;
        };
    }
}
