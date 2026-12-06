package com.project.template.support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 테스트 배치 test-block 이 열릴 때까지 기다리게 하는 문 (실행 중 상태를 만들기 위해). 최대 10초 뒤에는 스스로 끝난다 */
public final class TestBatchGate {

    private static volatile CountDownLatch latch = new CountDownLatch(0);

    private TestBatchGate() {
    }

    public static void reset() {
        latch = new CountDownLatch(1);
    }

    public static void open() {
        latch.countDown();
    }

    static void await() throws InterruptedException {
        latch.await(10, TimeUnit.SECONDS);
    }
}
