package io.github.seojs0823.permitkit.spring.internal;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.aopalliance.intercept.MethodInvocation;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.EvaluationException;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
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
