package com.example.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.time.LocalTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * @author: badBoy
 * @create: 2026-12-09 19:53
 * @Description:
 */
@RestController
@RequestMapping("/api/log")
public class LogController {

    // 使用独立的线程池处理异步任务，避免阻塞请求线程
    private final ExecutorService executor = Executors.newCachedThreadPool();

    @GetMapping(value = "/stream", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseBodyEmitter streamLogs(HttpServletResponse response) {
        // 告诉 Nginx 等反向代理：这个响应不要缓冲
        response.setHeader("X-Accel-Buffering", "no");
        // 可选：禁用浏览器缓存
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setContentType("text/plain;charset=UTF-8");
        // 超时设为 30 秒；传 -1L 表示不超时
        ResponseBodyEmitter emitter = new ResponseBodyEmitter(30_000L);

        executor.execute(() -> {
            try {
                for (int i = 1; i <= 10; i++) {
                    // 每次 send 都会立即将数据刷给客户端
                    emitter.send("消息 " + i + " @ " + LocalTime.now() + "\n");
                    Thread.sleep(500);
                }
                // 正常结束，必须调用 complete
                emitter.complete();
            } catch (Exception e) {
                // 异常时结束并传递错误
                emitter.completeWithError(e);
            }
        });

        return emitter;
    }

}
