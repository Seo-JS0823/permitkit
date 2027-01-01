package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.aopalliance.intercept.MethodInvocation;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.EvaluationException;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.SpelNode;
import org.springframework.expression.spel.ast.VariableReference;
import org.springframework.expression.spel.standard.SpelExpression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import io.github.seojs0823.permitkit.spring.RateLimit;
import io.github.seojs0823.permitkit.spring.RateLimitKeyException;

/**
 * {@link RateLimit#key()}의 표현식을 호출에 전달된 값으로 계산한다.
 */
final class RateLimitKeyResolver {

	private final ExpressionParser parser = new SpelExpressionParser();
	private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
	private final Map<String, Expression> expressions = new ConcurrentHashMap<>();
	
	void validate(String key, Method method) {
		SpelExpression expression;
		try {
			expression = (SpelExpression) parser.parseExpression(key);
		} catch (ParseException e) {
			throw new IllegalArgumentException(
					"invalid key expression: " + key, e);
		}
		checkVariables(expression.getAST(), availableVariables(method));
	}
	
	private Set<String> availableVariables(Method method) {
		Set<String> names = new HashSet<>(Set.of("#this", "#root"));
		for (int i = 0; i < method.getParameterCount(); i++) {
			names.add("#a" + i);
			names.add("#p" + i);
		}
		// -parameters 옵션 없이 컴파일 했으면 null이다.
		String[] discovered = parameterNames.getParameterNames(method);
		if (discovered != null) {
			for (String name : discovered) {
				names.add("#" + name);
			}
		}
		return names;
	}
	
	private static void checkVariables(SpelNode node, Set<String> available) {
		if (node instanceof VariableReference && !available.contains(node.toStringAST())) {
			throw new IllegalArgumentException(
					"unknown parameter in key: " + node.toStringAST() +
					" (check the name, or compile with -parameters)");
		}
		for (int i = 0; i < node.getChildCount(); i++) {
			checkVariables(node.getChild(i), available);
		}
	}
	
	/**
	 * @throws RateLimitKeyException 계산에 실패했거나 결과가 비어있는 경우
	 */
	String resolve(RateLimit rateLimit, Method method, MethodInvocation invocation) {
		Object[] arguments = invocation.getArguments();
		MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(
				invocation.getThis(), method, arguments, parameterNames);
		Expression expression = expressions.computeIfAbsent(rateLimit.key(), parser::parseExpression);
		
		Object value;
		try {
			value = expression.getValue(context);
		} catch (EvaluationException e) {
			throw new RateLimitKeyException(rateLimit.name(), "key: " + rateLimit.key(), e);
		}
		
		if (value == null || value.toString().isEmpty()) {
			throw new RateLimitKeyException(rateLimit.name(), "key: " + rateLimit.key(), null);
		}
		
		return value.toString();
	}
}
