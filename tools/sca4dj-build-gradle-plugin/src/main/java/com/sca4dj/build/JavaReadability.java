package com.sca4dj.build;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ConstantCaseLabelTree;
import com.sun.source.tree.ContinueTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.lang.model.element.Modifier;
import javax.lang.model.type.TypeKind;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** 整理 Java 控制流和语句注释，保留原有求值顺序。 */
final class JavaReadability {
    private JavaReadability() {
    }

    static String format(String source) {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("Java 可读性格式化需要 JDK");
        }
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            String current = source;
            while (true) {
                String input = current;
                var diagnostics = new DiagnosticCollector<JavaFileObject>();
                var file = new SimpleJavaFileObject(
                        URI.create("string:///JavaSource.java"),
                        JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                        return input;
                    }
                };
                var task = (JavacTask) compiler.getTask(
                        null,
                        files,
                        diagnostics,
                        List.of("-proc:none", "--source", "21"),
                        null,
                        List.of(file));
                var unit = task.parse().iterator().next();
                if (diagnostics.getDiagnostics().stream().anyMatch(item -> item.getKind() == Diagnostic.Kind.ERROR)) {
                    throw new IllegalArgumentException("无法解析 Java 源码: " + diagnostics.getDiagnostics());
                }
                Rewriter rewriter = new Rewriter(input, unit, Trees.instance(task).getSourcePositions());
                rewriter.scan(unit, null);
                if (rewriter.edits.isEmpty()) {
                    return spaceComments(current);
                }
                current = apply(input, rewriter.edits);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("无法读取 Java 源码", exception);
        }
    }

    private static Tree unwrapped(Tree tree) {
        while (tree instanceof ParenthesizedTree parentheses) {
            tree = parentheses.getExpression();
        }
        return tree;
    }

    private static boolean hasComment(String text) {
        return text.contains("//") || text.contains("/*") || text.contains("\\u");
    }

    private static boolean hasBinding(Tree tree) {
        return Boolean.TRUE.equals(new TreeScanner<Boolean, Void>() {
            @Override
            public Boolean scan(Tree nested, Void ignored) {
                if (nested != null && nested.getKind() == Tree.Kind.BINDING_PATTERN) {
                    return true;
                }
                return super.scan(nested, ignored);
            }

            @Override
            public Boolean reduce(Boolean first, Boolean second) {
                return Boolean.TRUE.equals(first) || Boolean.TRUE.equals(second);
            }
        }.scan(tree, null));
    }

    private static boolean exits(StatementTree statement) {
        return switch (statement) {
            case BlockTree block when !block.getStatements().isEmpty() -> exits(block.getStatements().getLast());
            case ReturnTree ignored -> true;
            default -> statement.getKind() == Tree.Kind.THROW
                    || statement.getKind() == Tree.Kind.BREAK
                    || statement.getKind() == Tree.Kind.CONTINUE;
        };
    }

    private static boolean logical(Tree tree) {
        return tree.getKind() == Tree.Kind.CONDITIONAL_AND || tree.getKind() == Tree.Kind.CONDITIONAL_OR;
    }

    private static String spaceComments(String source) {
        // Java 在识别注释和字符串前会展开 Unicode 转义。
        if (source.contains("\\u")) {
            return source;
        }
        List<Edit> edits = new ArrayList<>();
        int previousStandaloneCommentEnd = -1;
        for (int index = 0; index < source.length();) {
            char character = source.charAt(index);
            if (character == '"' || character == '\'') {
                String delimiter = source.startsWith("\"\"\"", index) ? "\"\"\"" : String.valueOf(character);
                index = endOfLiteral(source, index + delimiter.length(), delimiter);
                continue;
            }
            boolean lineComment = source.startsWith("//", index);
            if (!lineComment && !source.startsWith("/*", index)) {
                index++;
                continue;
            }
            int lineStart = source.lastIndexOf('\n', index - 1) + 1;
            int previousLineStart = source.lastIndexOf('\n', lineStart - 2) + 1;
            int commentEnd = lineComment ? source.indexOf('\n', index + 2) : source.indexOf("*/", index + 2);
            if (commentEnd < 0) {
                commentEnd = source.length();
            } else if (!lineComment) {
                commentEnd += 2;
            }
            if (source.substring(lineStart, index).isBlank()) {
                if (lineStart > 0
                        && previousStandaloneCommentEnd < previousLineStart
                        && !source.startsWith("/**", index)) {
                    String previousLine = source.substring(previousLineStart, lineStart - 1).strip();
                    if (!previousLine.isEmpty() && !previousLine.endsWith("{")) {
                        edits.add(new Edit(lineStart, lineStart, "\n"));
                    }
                }
                previousStandaloneCommentEnd = commentEnd;
            }
            index = commentEnd;
        }
        return apply(source, edits);
    }

    private static int endOfLiteral(String source, int index, String delimiter) {
        while (index < source.length()) {
            if (source.charAt(index) == '\\') {
                index += 2;
            } else if (source.startsWith(delimiter, index)) {
                return index + delimiter.length();
            } else {
                index++;
            }
        }
        return source.length();
    }

    private static String apply(String source, List<Edit> edits) {
        StringBuilder result = new StringBuilder(source);
        edits.sort(Comparator.comparingInt(Edit::start).reversed());
        for (Edit edit : edits) {
            result.replace(edit.start(), edit.end(), edit.text());
        }
        return result.toString();
    }

    private static final class Rewriter extends TreePathScanner<Void, Void> {
        private final CompilationUnitTree unit;

        private final SourcePositions positions;

        private final String source;

        private final List<Edit> edits = new ArrayList<>();

        private Rewriter(String source, CompilationUnitTree unit, SourcePositions positions) {
            this.source = source;
            this.unit = unit;
            this.positions = positions;
        }

        @Override
        public Void visitBlock(BlockTree block, Void ignored) {
            List<? extends StatementTree> statements = block.getStatements();
            for (int index = 0; index < statements.size(); index++) {
                StatementTree statement = statements.get(index);
                if (statement instanceof IfTree branch
                        && branch.getElseStatement() instanceof BlockTree alternative
                        && exits(branch.getThenStatement())
                        && !hasBinding(branch.getCondition())
                        && !hasBinding(alternative)
                        && alternative.getStatements()
                                .stream()
                                .noneMatch(this::declaresLocal)
                        && !hasComment(source.substring(end(branch.getThenStatement()), start(alternative)))) {
                    String contents = text(alternative);
                    edits.add(
                            new Edit(
                                    end(branch.getThenStatement()),
                                    end(alternative),
                                    "\n" + contents.substring(1, contents.length() - 1).strip()));
                    return null;
                }
                if (index + 1 < statements.size()
                        && statement instanceof IfTree first
                        && statements.get(index + 1) instanceof IfTree second
                        && sameReturn(first)
                        && sameReturn(second)
                        && !hasBinding(first.getCondition())
                        && !hasBinding(second.getCondition())
                        && !hasComment(text(first.getCondition()))
                        && !hasComment(text(second.getCondition()))
                        && !hasComment(source.substring(end(first.getCondition()), start(second.getCondition())))
                        && !hasComment(source.substring(end(second.getCondition()), end(second)))) {
                    edits.add(
                            new Edit(
                                    start(first),
                                    end(second),
                                    "if (" + orOperand(first.getCondition()) + " || "
                                            + orOperand(second.getCondition()) + ") { return; }"));
                    return null;
                }
            }
            if (!statements.isEmpty() && isLoopBody(block)) {
                StatementTree last = statements.getLast();
                if (last instanceof ContinueTree next
                        && next.getLabel() == null
                        && !hasComment(text(last))
                        && !hasComment(restOfLine(last))) {
                    int lineStart = source.lastIndexOf('\n', start(last) - 1) + 1;
                    int lineEnd = end(last) + restOfLine(last).length();
                    if (lineEnd < source.length()
                            && restOfLine(last).isBlank()
                            && source.substring(lineStart, start(last)).isBlank()) {
                        edits.add(new Edit(lineStart, lineEnd + 1, ""));
                    } else {
                        replace(last, "");
                    }
                    return null;
                }
            }
            return super.visitBlock(block, ignored);
        }

        @Override
        public Void visitIf(IfTree branch, Void ignored) {
            StatementTree then = branch.getThenStatement();
            StatementTree otherwise = branch.getElseStatement();
            if (then instanceof BlockTree block
                    && block.getStatements().isEmpty()
                    && !hasComment(text(block))
                    && otherwise instanceof BlockTree
                    && !hasBinding(branch.getCondition())
                    && !hasComment(source.substring(end(branch.getCondition()), start(otherwise)))) {
                Tree expression = unwrapped(branch.getCondition());
                String operand = (expression instanceof IdentifierTree || expression instanceof MethodInvocationTree)
                        && !hasComment(text(branch.getCondition())) ? text(expression) : text(branch.getCondition());
                replace(branch, "if (!" + operand + ") " + text(otherwise));
                return null;
            }
            if (getCurrentPath().getParentPath().getLeaf() instanceof BlockTree
                    && unwrapped(branch.getCondition()) instanceof BinaryTree comparison
                    && switch (comparison.getKind()) {
                        case GREATER_THAN, GREATER_THAN_EQUAL, LESS_THAN, LESS_THAN_EQUAL, EQUAL_TO, NOT_EQUAL_TO ->
                            true;
                        default -> false;
                    }
                    && comparison.getLeftOperand() instanceof UnaryTree increment
                    && increment.getKind() == Tree.Kind.PREFIX_INCREMENT
                    && increment.getExpression() instanceof IdentifierTree identifier
                    && comparison.getRightOperand() instanceof LiteralTree
                    && primitiveLocal(identifier, TypeKind.INT)
                    && !hasComment(text(increment))) {
                edits.add(new Edit(start(branch), start(branch), text(identifier) + "++;\n"));
                replace(increment, text(identifier));
                return null;
            }
            if (then instanceof BlockTree first
                    && otherwise instanceof BlockTree second
                    && shareTail(first, second)
                    && !hasBinding(branch)
                    && getCurrentPath().getParentPath().getLeaf() instanceof BlockTree) {
                StatementTree firstTail = first.getStatements().getLast();
                StatementTree secondTail = second.getStatements().getLast();
                edits.add(new Edit(start(firstTail), end(firstTail), ""));
                edits.add(new Edit(start(secondTail), end(secondTail), ""));
                edits.add(new Edit(end(branch), end(branch), "\n" + text(firstTail)));
                return null;
            }
            boolean wrapped = wrap(then);
            if (otherwise != null && !(otherwise instanceof IfTree)) {
                wrapped |= wrap(otherwise);
            }
            return wrapped ? null : super.visitIf(branch, ignored);
        }

        @Override
        public Void visitForLoop(ForLoopTree loop, Void ignored) {
            return wrap(loop.getStatement()) ? null : super.visitForLoop(loop, ignored);
        }

        @Override
        public Void visitEnhancedForLoop(EnhancedForLoopTree loop, Void ignored) {
            return wrap(loop.getStatement()) ? null : super.visitEnhancedForLoop(loop, ignored);
        }

        @Override
        public Void visitWhileLoop(WhileLoopTree loop, Void ignored) {
            if (unwrapped(loop.getCondition()) instanceof BinaryTree comparison
                    && comparison.getKind() == Tree.Kind.NOT_EQUAL_TO
                    && unwrapped(comparison.getLeftOperand()) instanceof AssignmentTree assignment
                    && assignment.getVariable() instanceof IdentifierTree identifier
                    && local(identifier) != null
                    && assignment.getExpression() instanceof MethodInvocationTree
                    && comparison.getRightOperand().getKind() == Tree.Kind.NULL_LITERAL
                    && loop.getStatement() instanceof BlockTree block
                    && !hasComment(text(loop.getCondition()))
                    && source.substring(end(loop.getCondition()), start(block)).isBlank()) {
                String contents = text(block);
                replace(
                        loop,
                        "while (true) {\n" + text(assignment) + ";\nif (" + text(identifier)
                                + " == null) { break; }\n" + contents.substring(1));
                return null;
            }
            return wrap(loop.getStatement()) ? null : super.visitWhileLoop(loop, ignored);
        }

        @Override
        public Void visitDoWhileLoop(DoWhileLoopTree loop, Void ignored) {
            return wrap(loop.getStatement()) ? null : super.visitDoWhileLoop(loop, ignored);
        }

        @Override
        public Void visitSwitch(SwitchTree selection, Void ignored) {
            return mergeCases(selection.getCases()) ? null : super.visitSwitch(selection, ignored);
        }

        @Override
        public Void visitSwitchExpression(SwitchExpressionTree selection, Void ignored) {
            return mergeCases(selection.getCases()) ? null : super.visitSwitchExpression(selection, ignored);
        }

        @Override
        public Void visitCase(CaseTree branch, Void ignored) {
            return branch.getBody() instanceof StatementTree statement
                    && statement.getKind() == Tree.Kind.THROW
                    && wrap(statement) ? null : super.visitCase(branch, ignored);
        }

        @Override
        public Void visitBinary(BinaryTree expression, Void ignored) {
            for (ExpressionTree operand : List.of(expression.getLeftOperand(), expression.getRightOperand())) {
                if (logical(expression) && logical(operand) && expression.getKind() != operand.getKind()) {
                    replace(operand, "(" + text(operand) + ")");
                    return null;
                }
            }
            return super.visitBinary(expression, ignored);
        }

        @Override
        public Void visitUnary(UnaryTree expression, Void ignored) {
            if (expression.getKind() == Tree.Kind.LOGICAL_COMPLEMENT
                    && unwrapped(expression.getExpression()) instanceof BinaryTree comparison
                    && (comparison.getKind() == Tree.Kind.EQUAL_TO || comparison.getKind() == Tree.Kind.NOT_EQUAL_TO)
                    && !hasComment(text(expression))) {
                String operator = comparison.getKind() == Tree.Kind.EQUAL_TO ? " != " : " == ";
                String reversed = text(comparison.getLeftOperand()) + operator + text(comparison.getRightOperand());
                Tree parent = getCurrentPath().getParentPath().getLeaf();
                replace(
                        expression,
                        parent instanceof ParenthesizedTree || parent instanceof ReturnTree
                                ? reversed
                                : "(" + reversed + ")");
                return null;
            }
            return super.visitUnary(expression, ignored);
        }

        @Override
        public Void visitVariable(VariableTree declaration, Void ignored) {
            if (getCurrentPath().getParentPath().getLeaf() instanceof BlockTree block
                    && block.getStatements().contains(declaration)
                    && !declaration.getModifiers().getFlags().contains(Modifier.FINAL)
                    && (declaration.getType() instanceof PrimitiveTypeTree
                            || (declaration.getType() instanceof IdentifierTree type
                                    && type.getName().contentEquals("String")))
                    && declaration.getInitializer() instanceof ConditionalExpressionTree choice
                    && (unwrapped(choice.getTrueExpression()) instanceof ConditionalExpressionTree
                            || unwrapped(choice.getFalseExpression()) instanceof ConditionalExpressionTree)
                    && constantBranchKind(choice) != null
                    && !hasBinding(choice)
                    && !hasComment(source.substring(end(declaration.getType()), end(declaration)))) {
                int typeEnd = end(declaration.getType());
                int initStart = start(choice);
                String prefix = source.substring(start(declaration), typeEnd);
                String declarator = source.substring(typeEnd, initStart).strip();
                if (declarator.equals(declaration.getName() + " =")
                        && text(declaration).stripTrailing().endsWith(";")
                        && block.getStatements()
                                .stream()
                                .noneMatch(
                                        other -> other != declaration
                                                && other instanceof VariableTree
                                                && start(other) == start(declaration))) {
                    String name = declaration.getName().toString();
                    replace(declaration, prefix + " " + name + ";\n" + assignments(choice, name));
                    return null;
                }
            }
            return super.visitVariable(declaration, ignored);
        }

        private static Tree.Kind constantBranchKind(Tree tree) {
            Tree node = unwrapped(tree);
            if (node instanceof ConditionalExpressionTree branch) {
                Tree.Kind first = constantBranchKind(branch.getTrueExpression());
                return first == constantBranchKind(branch.getFalseExpression()) ? first : null;
            }
            return switch (node.getKind()) {
                case STRING_LITERAL, BOOLEAN_LITERAL, INT_LITERAL, LONG_LITERAL, CHAR_LITERAL -> node.getKind();
                default -> null;
            };
        }

        private String assignments(Tree tree, String name) {
            if (!(unwrapped(tree) instanceof ConditionalExpressionTree branch)) {
                return name + " = " + text(unwrapped(tree)) + ";";
            }
            String otherwise = unwrapped(branch.getFalseExpression()) instanceof ConditionalExpressionTree
                    ? assignments(branch.getFalseExpression(), name)
                    : "{\n" + assignments(branch.getFalseExpression(), name) + "\n}";
            return "if (" + text(branch.getCondition()) + ") {\n" + assignments(branch.getTrueExpression(), name)
                    + "\n} else " + otherwise;
        }

        @Override
        public Void visitConditionalExpression(ConditionalExpressionTree expression, Void ignored) {
            if (expression.getTrueExpression().getKind() == Tree.Kind.BOOLEAN_LITERAL
                    && expression.getFalseExpression().getKind() == Tree.Kind.BOOLEAN_LITERAL
                    && !hasComment(text(expression))) {
                boolean whenTrue = (Boolean) ((LiteralTree) expression.getTrueExpression()).getValue();
                boolean whenFalse = (Boolean) ((LiteralTree) expression.getFalseExpression()).getValue();
                if (whenTrue != whenFalse) {
                    Tree condition = unwrapped(expression.getCondition());
                    if (whenTrue
                            && condition instanceof IdentifierTree name
                            && primitiveLocal(name, TypeKind.BOOLEAN)) {
                        replace(expression, text(name));
                        return null;
                    }
                    if (!whenTrue) {
                        replace(expression, "!(" + text(condition) + ")");
                        return null;
                    }
                }
            }
            return super.visitConditionalExpression(expression, ignored);
        }

        @Override
        public Void visitExpressionStatement(ExpressionStatementTree statement, Void ignored) {
            if (getCurrentPath().getParentPath().getLeaf() instanceof BlockTree
                    && statement.getExpression() instanceof AssignmentTree outer
                    && outer.getVariable() instanceof IdentifierTree left
                    && outer.getExpression() instanceof AssignmentTree inner
                    && inner.getVariable() instanceof IdentifierTree right
                    && inner.getExpression().getKind() == Tree.Kind.INT_LITERAL
                    && primitiveLocal(left, TypeKind.INT)
                    && primitiveLocal(right, TypeKind.INT)
                    && !hasComment(text(statement))) {
                replace(statement, text(inner) + ";\n" + text(left) + " = " + text(inner.getExpression()) + ";");
                return null;
            }
            return super.visitExpressionStatement(statement, ignored);
        }

        private boolean primitiveLocal(IdentifierTree identifier, TypeKind type) {
            VariableTree variable = local(identifier);
            return variable != null
                    && variable.getType() instanceof PrimitiveTypeTree primitive
                    && primitive.getPrimitiveTypeKind() == type;
        }

        private VariableTree local(IdentifierTree identifier) {
            Tree child = getCurrentPath().getLeaf();
            for (TreePath path = getCurrentPath().getParentPath(); path != null; path = path.getParentPath()) {
                Tree parent = path.getLeaf();
                if (parent instanceof BlockTree block) {
                    VariableTree match = null;
                    for (StatementTree statement : block.getStatements()) {
                        if (start(statement) > start(child) || statement == child) {
                            break;
                        }
                        if (statement instanceof VariableTree variable
                                && variable.getName().equals(identifier.getName())) {
                            match = variable;
                        }
                    }
                    if (match != null) {
                        return match;
                    }
                } else if (parent instanceof MethodTree method) {
                    return method.getParameters()
                            .stream()
                            .filter(parameter -> parameter.getName().equals(identifier.getName()))
                            .findFirst()
                            .orElse(null);
                } else if (!(parent instanceof ExpressionTree
                        || parent instanceof IfTree
                        || parent instanceof ReturnTree
                        || parent instanceof ExpressionStatementTree
                        || parent instanceof WhileLoopTree
                        || parent instanceof DoWhileLoopTree
                        || parent instanceof VariableTree)) {
                    return null;
                }
                child = parent;
            }
            return null;
        }

        private boolean shareTail(BlockTree first, BlockTree second) {
            var firstStatements = first.getStatements();
            var secondStatements = second.getStatements();
            if (firstStatements.size() < 2
                    || secondStatements.size() < 2
                    || firstStatements.stream().anyMatch(this::declaresLocal)
                    || secondStatements.stream().anyMatch(this::declaresLocal)) {
                return false;
            }
            StatementTree firstTail = firstStatements.getLast();
            StatementTree secondTail = secondStatements.getLast();
            return firstTail instanceof ExpressionStatementTree action
                    && action.getExpression() instanceof MethodInvocationTree
                    && text(firstTail).equals(text(secondTail))
                    && !hasComment(source.substring(end(firstStatements.get(firstStatements.size() - 2)), end(first)))
                    && !hasComment(
                            source.substring(end(secondStatements.get(secondStatements.size() - 2)), end(second)));
        }

        private boolean declaresLocal(StatementTree statement) {
            return statement instanceof VariableTree || statement instanceof ClassTree;
        }

        private static boolean sameReturn(IfTree branch) {
            return branch.getElseStatement() == null
                    && ((branch.getThenStatement() instanceof ReturnTree direct && direct.getExpression() == null)
                            || (branch.getThenStatement() instanceof BlockTree block
                                    && block.getStatements().size() == 1
                                    && block.getStatements().getFirst() instanceof ReturnTree single
                                    && single.getExpression() == null));
        }

        private static boolean isLoopBody(BlockTree block, Tree parent) {
            return switch (parent) {
                case ForLoopTree loop -> loop.getStatement() == block;
                case EnhancedForLoopTree loop -> loop.getStatement() == block;
                case WhileLoopTree loop -> loop.getStatement() == block;
                case DoWhileLoopTree loop -> loop.getStatement() == block;
                default -> false;
            };
        }

        private boolean isLoopBody(BlockTree block) {
            return isLoopBody(block, getCurrentPath().getParentPath().getLeaf());
        }

        private String orOperand(ExpressionTree condition) {
            String expression = text(unwrapped(condition));
            return logical(unwrapped(condition))
                    || unwrapped(condition) instanceof UnaryTree
                    || unwrapped(condition) instanceof MethodInvocationTree
                    || unwrapped(condition) instanceof IdentifierTree
                            ? expression
                            : "(" + expression + ")";
        }

        private boolean mergeCases(List<? extends CaseTree> cases) {
            for (int index = 1; index < cases.size(); index++) {
                CaseTree first = cases.get(index - 1);
                CaseTree second = cases.get(index);
                if (identifierLabels(first)
                        && identifierLabels(second)
                        && text(first.getBody()).equals(text(second.getBody()))
                        && !hasComment(
                                source.substring(
                                        end(first.getLabels().getLast()),
                                        end(second.getLabels().getLast())))) {
                    String labels = source
                            .substring(start(second.getLabels().getFirst()), end(second.getLabels().getLast()));
                    edits.add(
                            new Edit(
                                    end(first.getLabels().getLast()),
                                    end(second.getLabels().getLast()),
                                    ", " + labels));
                    return true;
                }
            }
            return false;
        }

        private static boolean identifierLabels(CaseTree branch) {
            return branch.getCaseKind() == CaseTree.CaseKind.RULE
                    && branch.getGuard() == null
                    && branch.getLabels()
                            .stream()
                            .allMatch(
                                    label -> label instanceof ConstantCaseLabelTree constant
                                            && constant.getConstantExpression() instanceof IdentifierTree);
        }

        private boolean wrap(StatementTree statement) {
            if (statement.getKind() == Tree.Kind.BLOCK || statement.getKind() == Tree.Kind.EMPTY_STATEMENT) {
                return false;
            }
            int limit = end(statement);
            int lineEnd = source.indexOf('\n', limit);
            if (lineEnd >= 0 && source.substring(limit, lineEnd).stripLeading().startsWith("//")) {
                limit = lineEnd;
            }
            edits.add(new Edit(start(statement), limit, "{\n" + source.substring(start(statement), limit) + "\n}"));
            return true;
        }

        private String restOfLine(Tree tree) {
            int nextLine = source.indexOf('\n', end(tree));
            return source.substring(end(tree), nextLine == -1 ? source.length() : nextLine);
        }

        private int start(Tree tree) {
            return Math.toIntExact(positions.getStartPosition(unit, tree));
        }

        private int end(Tree tree) {
            return Math.toIntExact(positions.getEndPosition(unit, tree));
        }

        private String text(Tree tree) {
            return source.substring(start(tree), end(tree));
        }

        private void replace(Tree tree, String text) {
            edits.add(new Edit(start(tree), end(tree), text));
        }
    }

    private static final class Edit {
        private final String text;

        private final int end;

        private final int start;

        private Edit(int start, int end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }

        private int start() {
            return start;
        }

        private int end() {
            return end;
        }

        private String text() {
            return text;
        }
    }
}
