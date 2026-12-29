package io.github.seojs0823.permitkit.internal;

import java.time.Duration;

import io.github.seojs0823.permitkit.RateLimitStore;
import io.github.seojs0823.permitkit.storetest.RateLimitStoreContract;

/**
 * {@link MapRateLimitStore}에 대한 저장소 계약 테스트.
 *
 * <p>{@link FakeTime}으로 시간을 제어하므로 실제로 기다리지 않고 만료를 검증한다.
 */
class MapRateLimitStoreTest extends RateLimitStoreContract {

    private final FakeTime time = new FakeTime();
    private final RateLimitStore store = new MapRateLimitStore(time);

    @Override
    protected RateLimitStore store() {
        return store;
    }

    @Override
    protected void pass(Duration duration) {
        time.sleep(duration);
    }
}