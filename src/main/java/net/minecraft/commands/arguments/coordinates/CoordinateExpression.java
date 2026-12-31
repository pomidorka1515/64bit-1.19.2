package net.minecraft.commands.arguments.coordinates;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.regex.Pattern;
import net.minecraft.core.Int1088;

/** Command-only exact arithmetic. Never use the fixed-width world type for intermediates. */
public final class CoordinateExpression {
    private static final int MAX_LENGTH = 4096;
    private static final int MAX_BITS = 16384;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_OPERATIONS = 1024;
    private static final MathContext ROOT_CONTEXT = new MathContext(100, RoundingMode.HALF_EVEN);
    private static final BigDecimal ROOT_EPSILON = BigDecimal.ONE.scaleByPowerOfTen(-ROOT_CONTEXT.getPrecision() - 8);
    private static final Pattern SCIENTIFIC = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)[eE][+-]?[0-9]+");
    private static final BigInteger MIN = BigInteger.ONE.shiftLeft(1087).negate();
    private static final BigInteger LIMIT = MIN.negate();
    public static final Value ZERO = new Value(BigInteger.ZERO, BigInteger.ONE);
    public static final Value ONE = new Value(BigInteger.ONE, BigInteger.ONE);

    private CoordinateExpression() {}

    public static Value parse(String text) {
        return parse(text, false);
    }

    /** Evaluates without the coordinate parser's defensive length, depth, operation, or size caps. */
    public static Value parseUnbounded(String text) {
        return parse(text, true);
    }

    private static Value parse(String text, boolean unbounded) {
        if (unbounded) {
            text = text.strip().replaceAll("\\s*([()+*/^,-])\\s*", "$1");
            if (text.chars().anyMatch(Character::isWhitespace))
                throw invalid("Unexpected whitespace inside coordinate expression");
        }
        if (text.isEmpty() || !unbounded && text.length() > MAX_LENGTH)
            throw invalid("Coordinate expression is empty or too long");
        for (int i = 0; i < text.length(); i++)
            if (Character.isWhitespace(text.charAt(i)))
                throw invalid("Whitespace inside coordinate");
        if (SCIENTIFIC.matcher(text).matches()) {
            try {
                return decimal(new BigDecimal(text), unbounded);
            } catch (ArithmeticException exception) {
                throw invalid("Scientific exponent is too large");
            }
        }
        Parser parser = new Parser(text, unbounded);
        Value result = parser.expression();
        if (parser.cursor != text.length())
            throw invalid("Unexpected character at " + parser.cursor);
        return result;
    }

    private static Value decimal(BigDecimal decimal) {
        return decimal(decimal, false);
    }

    private static Value decimal(BigDecimal decimal, boolean unbounded) {
        if (decimal.signum() == 0)
            return unbounded ? new Value(BigInteger.ZERO, BigInteger.ONE, true) : ZERO;
        int scale = decimal.scale();
        if (!unbounded && Math.abs((long) scale) * 4 > MAX_BITS)
            throw invalid("Coordinate expression is too complex");
        return scale >= 0
                ? new Value(decimal.unscaledValue(), BigInteger.TEN.pow(scale), unbounded)
                : new Value(decimal.unscaledValue().multiply(BigInteger.TEN.pow(-scale)), BigInteger.ONE, unbounded);
    }

    private static NumberFormatException invalid(String message) {
        return new NumberFormatException(message);
    }

    /** Reduced rational; rounding is deferred until the final block/fraction conversion. */
    public static final class Value {
        private static final BigDecimal LN_TEN = logMantissa(BigDecimal.TEN);
        private final BigInteger numerator;
        private final BigInteger denominator;
        private final boolean unbounded;

        public Value(BigInteger numerator, BigInteger denominator) {
            this(numerator, denominator, false);
        }

        private Value(BigInteger numerator, BigInteger denominator, boolean unbounded) {
            if (denominator.signum() == 0)
                throw invalid("Division by zero");
            if (!unbounded && (numerator.abs().bitLength() > MAX_BITS || denominator.abs().bitLength() > MAX_BITS))
                throw invalid("Coordinate expression is too complex");
            if (denominator.signum() < 0) {
                numerator = numerator.negate();
                denominator = denominator.negate();
            }
            BigInteger gcd = numerator.gcd(denominator);
            this.numerator = numerator.divide(gcd);
            this.denominator = denominator.divide(gcd);
            this.unbounded = unbounded;
        }

        public BigInteger numerator() {
            return numerator;
        }

        public BigInteger denominator() {
            return denominator;
        }

        public Value add(Value other) {
            return new Value(numerator.multiply(other.denominator).add(other.numerator.multiply(denominator)), denominator.multiply(other.denominator), unbounded || other.unbounded);
        }

        public Value negate() {
            return new Value(numerator.negate(), denominator, unbounded);
        }

        private Value multiply(Value other) {
            return new Value(numerator.multiply(other.numerator), denominator.multiply(other.denominator), unbounded || other.unbounded);
        }

        private Value divide(Value other) {
            return new Value(numerator.multiply(other.denominator), denominator.multiply(other.numerator), unbounded || other.unbounded);
        }

        public String toDisplayString() {
            try {
                return new BigDecimal(numerator).divide(new BigDecimal(denominator)).stripTrailingZeros().toPlainString();
            } catch (ArithmeticException exception) {
                return numerator + "/" + denominator;
            }
        }

        public BigInteger floor() {
            BigInteger[] parts = numerator.divideAndRemainder(denominator);
            return parts[1].signum() < 0 ? parts[0].subtract(BigInteger.ONE) : parts[0];
        }

        public boolean isInteger() {
            return denominator.equals(BigInteger.ONE);
        }

        /** Exact decimal formatting for terminating values, e.g. centered integral inputs. */
        public String toDecimalString() {
            return new BigDecimal(numerator).divide(new BigDecimal(denominator)).toPlainString();
        }

        public void checkBounds() {
            if (numerator.compareTo(MIN.multiply(denominator)) < 0 || numerator.compareTo(LIMIT.multiply(denominator)) >= 0)
                throw invalid("Coordinate outside horizontal world bounds");
        }

        public Split split() {
            checkBounds();
            BigInteger integral = floor();
            BigInteger remainder = numerator.subtract(integral.multiply(denominator));
            double fraction = ratioToDouble(remainder, denominator);
            if (fraction >= 1.0D) {
                if (numerator.signum() < 0 || integral.equals(LIMIT.subtract(BigInteger.ONE)))
                    fraction = Math.nextDown(1.0D);
                else {
                    integral = integral.add(BigInteger.ONE);
                    fraction = 0.0D;
                }
            }
            return new Split(Int1088.parseDecimal(integral.toString()), fraction);
        }

        /** Derived selector box endpoints retain the existing world-edge saturation policy. */
        public Split splitSaturated() {
            if (numerator.compareTo(MIN.multiply(denominator)) < 0)
                return new Split(Int1088.MIN, 0.0D);
            if (numerator.compareTo(LIMIT.multiply(denominator)) >= 0)
                return new Split(Int1088.MAX, Math.nextDown(1.0D));
            return split();
        }

        public double doubleValue() {
            double value = ratioToDouble(numerator, denominator);
            return Double.isFinite(value) ? value : Math.copySign(Double.MAX_VALUE, value);
        }

        public static Value fromSplit(Int1088 block, double fraction) {
            return new Value(new BigInteger(block.toDecimalString()), BigInteger.ONE).add(decimal(new BigDecimal(fraction)));
        }

        /** Correctly rounded binary conversion, including halfway ties and subnormals. */
        private static double ratioToDouble(BigInteger numerator, BigInteger denominator) {
            if (numerator.signum() == 0)
                return 0.0D;
            boolean negative = numerator.signum() < 0;
            BigInteger magnitude = numerator.abs();
            int exponent = magnitude.bitLength() - denominator.bitLength();
            int comparison = exponent >= 0 ? magnitude.compareTo(denominator.shiftLeft(exponent)) : magnitude.shiftLeft(-exponent).compareTo(denominator);
            if (comparison < 0)
                exponent--;
            if (exponent > 1023)
                return negative ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            int unit = Math.max(exponent - 52, -1074);
            BigInteger scaledNumerator = unit < 0 ? magnitude.shiftLeft(-unit) : magnitude;
            BigInteger scaledDenominator = unit > 0 ? denominator.shiftLeft(unit) : denominator;
            BigInteger[] parts = scaledNumerator.divideAndRemainder(scaledDenominator);
            int halfway = parts[1].shiftLeft(1).compareTo(scaledDenominator);
            if (halfway > 0 || halfway == 0 && parts[0].testBit(0))
                parts[0] = parts[0].add(BigInteger.ONE);
            double result = Math.scalb(parts[0].doubleValue(), unit);
            return negative ? -result : result;
        }

        private Value power(Value exponent) {
            if (!exponent.isInteger())
                throw invalid("Exponent must be an integer");
            BigInteger e = exponent.numerator;
            if (e.signum() == 0)
                return new Value(BigInteger.ONE, BigInteger.ONE, unbounded);
            if (numerator.signum() == 0) {
                if (e.signum() < 0)
                    throw invalid("Division by zero");
                return new Value(BigInteger.ZERO, BigInteger.ONE, unbounded);
            }
            if (numerator.abs().equals(BigInteger.ONE) && denominator.equals(BigInteger.ONE))
                return new Value(numerator.signum() < 0 && e.testBit(0) ? BigInteger.ONE.negate() : BigInteger.ONE, BigInteger.ONE, unbounded);
            if (!unbounded && e.abs().compareTo(BigInteger.valueOf(MAX_BITS)) > 0)
                throw invalid("Coordinate expression is too complex");
            if (!unbounded && (long) Math.max(numerator.abs().bitLength(), denominator.bitLength()) * e.abs().intValue() > MAX_BITS)
                throw invalid("Coordinate expression is too complex");
            BigInteger n = unbounded ? pow(numerator, e.abs()) : numerator.pow(e.abs().intValue());
            BigInteger d = unbounded ? pow(denominator, e.abs()) : denominator.pow(e.abs().intValue());
            return e.signum() < 0 ? new Value(d, n, unbounded) : new Value(n, d, unbounded);
        }

        private static BigInteger pow(BigInteger base, BigInteger exponent) {
            BigInteger result = BigInteger.ONE;
            while (exponent.signum() != 0) {
                if (exponent.testBit(0))
                    result = result.multiply(base);
                exponent = exponent.shiftRight(1);
                if (exponent.signum() != 0)
                    base = base.multiply(base);
            }
            return result;
        }

        private Value squareRoot() {
            return root(BigInteger.TWO);
        }

        private Value cubeRoot() {
            return root(BigInteger.valueOf(3));
        }

        private Value root(Value degree) {
            if (!degree.isInteger() || degree.numerator.signum() <= 0 || !unbounded && degree.numerator.compareTo(BigInteger.valueOf(MAX_BITS)) > 0)
                throw invalid("Root degree must be a positive integer");
            return root(degree.numerator);
        }

        private Value root(BigInteger degree) {
            if (degree.signum() <= 0 || !unbounded && degree.compareTo(BigInteger.valueOf(MAX_BITS)) > 0)
                throw invalid("Root degree must be a positive integer");
            if (degree.equals(BigInteger.ONE))
                return new Value(numerator, denominator, unbounded);

            boolean negative = numerator.signum() < 0;
            if (negative && !degree.testBit(0))
                throw invalid("Even root of a negative value");

            if (numerator.signum() == 0)
                return ZERO;

            if (degree.bitLength() < 31) {
                BigInteger numeratorRoot = exactIntegerRoot(numerator.abs(), degree.intValue());
                BigInteger denominatorRoot = exactIntegerRoot(denominator, degree.intValue());
                if (numeratorRoot != null && denominatorRoot != null)
                    return new Value(negative ? numeratorRoot.negate() : numeratorRoot, denominatorRoot, unbounded);
            }

            BigDecimal value = new BigDecimal(numerator.abs()).divide(new BigDecimal(denominator), ROOT_CONTEXT);
            BigDecimal result = exp(naturalLog(value).divide(new BigDecimal(degree), ROOT_CONTEXT));
            return decimal(negative ? result.negate() : result, unbounded);
        }

        private static BigInteger exactIntegerRoot(BigInteger value, int degree) {
            if (degree == 1 || value.equals(BigInteger.ONE))
                return value;
            if (degree > value.bitLength())
                return null;
            if (degree == 2) {
                BigInteger[] root = value.sqrtAndRemainder();
                return root[1].signum() == 0 ? root[0] : null;
            }

            BigInteger degreeValue = BigInteger.valueOf(degree);
            BigInteger degreeMinusOne = degreeValue.subtract(BigInteger.ONE);
            BigInteger result = BigInteger.ONE.shiftLeft((value.bitLength() + degree - 1) / degree);
            while (true) {
                BigInteger power = result.pow(degree - 1);
                BigInteger next = result.multiply(degreeMinusOne).add(value.divide(power)).divide(degreeValue);
                if (next.compareTo(result) >= 0)
                    break;
                result = next;
            }
            return result.pow(degree).equals(value) ? result : null;
        }

        private static BigDecimal naturalLog(BigDecimal value) {
            int exponent = value.precision() - value.scale() - 1;
            BigDecimal mantissa = value.scaleByPowerOfTen(-exponent);
            return LN_TEN.multiply(BigDecimal.valueOf(exponent), ROOT_CONTEXT).add(logMantissa(mantissa), ROOT_CONTEXT);
        }

        private static BigDecimal logMantissa(BigDecimal value) {
            BigDecimal z = value.subtract(BigDecimal.ONE).divide(value.add(BigDecimal.ONE), ROOT_CONTEXT);
            if (z.signum() == 0)
                return BigDecimal.ZERO;

            BigDecimal zSquared = z.multiply(z, ROOT_CONTEXT);
            BigDecimal term = z;
            BigDecimal sum = z;
            for (int index = 1; term.abs().compareTo(ROOT_EPSILON) >= 0; index++) {
                term = term.multiply(zSquared, ROOT_CONTEXT);
                sum = sum.add(term.divide(BigDecimal.valueOf(2L * index + 1L), ROOT_CONTEXT), ROOT_CONTEXT);
            }
            return sum.multiply(BigDecimal.valueOf(2), ROOT_CONTEXT);
        }

        private static BigDecimal exp(BigDecimal value) {
            int reductions = 0;
            BigDecimal reduced = value;
            while (reduced.abs().compareTo(new BigDecimal("0.1")) > 0) {
                reduced = reduced.divide(BigDecimal.valueOf(2), ROOT_CONTEXT);
                reductions++;
            }

            BigDecimal sum = BigDecimal.ONE;
            BigDecimal term = BigDecimal.ONE;
            for (int index = 1; term.abs().compareTo(ROOT_EPSILON) >= 0; index++) {
                term = term.multiply(reduced, ROOT_CONTEXT).divide(BigDecimal.valueOf(index), ROOT_CONTEXT);
                sum = sum.add(term, ROOT_CONTEXT);
            }
            for (int i = 0; i < reductions; i++)
                sum = sum.multiply(sum, ROOT_CONTEXT);
            return sum;
        }

        private Value tetrate(Value height) {
            if (!height.isInteger() || height.numerator.signum() < 0)
                throw invalid("Tetration height must be a nonnegative integer");
            if (height.numerator.signum() == 0)
                return new Value(BigInteger.ONE, BigInteger.ONE, unbounded);
            if (equals(ONE))
                return new Value(BigInteger.ONE, BigInteger.ONE, unbounded);
            if (equals(ZERO))
                return new Value(height.numerator.testBit(0) ? BigInteger.ZERO : BigInteger.ONE, BigInteger.ONE, unbounded);
            if (!unbounded && height.numerator.compareTo(BigInteger.valueOf(MAX_DEPTH)) > 0)
                throw invalid("Coordinate expression is too complex");
            Value result = new Value(BigInteger.ONE, BigInteger.ONE, unbounded);
            if (unbounded) {
                BigInteger remaining = height.numerator;
                while (remaining.signum() > 0) {
                    result = power(result);
                    remaining = remaining.subtract(BigInteger.ONE);
                }
            } else {
                for (int i = 0; i < height.numerator.intValue(); i++) result = power(result);
            }
            return result;
        }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Value value && numerator.equals(value.numerator) && denominator.equals(value.denominator);
        }

        @Override
        public int hashCode() {
            return 31 * numerator.hashCode() + denominator.hashCode();
        }

        @Override
        public String toString() {
            return "Value[numerator=" + numerator + ", denominator=" + denominator + "]";
        }
    }

    public record Split(Int1088 block, double fraction) {}

    private static final class Parser {
        private final String text;
        private int cursor;
        private int depth;
        private int operations;
        private final boolean unbounded;

        Parser(String text, boolean unbounded) {
            this.text = text;
            this.unbounded = unbounded;
        }

        private boolean take(String token) {
            if (!text.startsWith(token, cursor))
                return false;
            cursor += token.length();
            if (!unbounded && ++operations > MAX_OPERATIONS)
                throw invalid("Coordinate expression is too complex");
            return true;
        }

        private void enter() {
            if (++depth > MAX_DEPTH && !unbounded)
                throw invalid("Coordinate expression is nested too deeply");
        }

        private Value expression() {
            Value value = product();
            while (true) {
                if (take("+"))
                    value = value.add(product());
                else if (take("-"))
                    value = value.add(product().negate());
                else
                    return value;
            }
        }

        private Value product() {
            Value value = unary();
            while (true) {
                if (text.startsWith("**", cursor))
                    return value;
                else if (take("*"))
                    value = value.multiply(unary());
                else if (take("//"))
                    value = new Value(value.divide(unary()).floor(), BigInteger.ONE, unbounded);
                else if (take("/"))
                    value = value.divide(unary());
                else
                    return value;
            }
        }

        private Value unary() {
            enter();
            try {
                if (take("+"))
                    return unary();
                if (take("-"))
                    return unary().negate();
                return power();
            } finally {
                depth--;
            }
        }

        private Value power() {
            Value value = tower();
            if (take("**") || take("^"))
                return value.power(unary());
            return value;
        }

        private Value tower() {
            enter();
            try {
                Value value = atom();
                return take("^^") ? value.tetrate(towerHeight()) : value;
            } finally {
                depth--;
            }
        }

        private Value towerHeight() {
            enter();
            try {
                if (take("+"))
                    return towerHeight();
                if (take("-"))
                    return towerHeight().negate();
                return tower();
            } finally {
                depth--;
            }
        }

        private Value atom() {
            if (take("sqrt"))
                return singleArgumentFunction("sqrt");
            if (take("cbrt"))
                return singleArgumentFunction("cbrt");
            if (take("root"))
                return rootFunction();
            if (take("(")) {
                Value value = expression();
                if (!take(")"))
                    throw invalid("Expected closing parenthesis");
                return value;
            }
            int start = cursor;
            while (cursor < text.length() && digit(text.charAt(cursor))) cursor++;
            if (cursor < text.length() && text.charAt(cursor) == '.') {
                cursor++;
                while (cursor < text.length() && digit(text.charAt(cursor))) cursor++;
            }
            if (start == cursor || text.substring(start, cursor).equals("."))
                throw invalid("Expected number at " + start);
            return decimal(new BigDecimal(text.substring(start, cursor)), unbounded);
        }

        private Value singleArgumentFunction(String name) {
            enter();
            try {
                if (!take("("))
                    throw invalid("Expected opening parenthesis after " + name);
                Value argument = expression();
                if (!take(")"))
                    throw invalid("Expected closing parenthesis after " + name);
                return name.equals("sqrt") ? argument.squareRoot() : argument.cubeRoot();
            } finally {
                depth--;
            }
        }

        private Value rootFunction() {
            enter();
            try {
                if (!take("("))
                    throw invalid("Expected opening parenthesis after root");
                Value degree = expression();
                if (!take(","))
                    throw invalid("Expected comma between root arguments");
                Value radicand = expression();
                if (!take(")"))
                    throw invalid("Expected closing parenthesis after root");
                return radicand.root(degree);
            } finally {
                depth--;
            }
        }

        private static boolean digit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
