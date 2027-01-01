package io.compliance.scanner.grpc;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
public class GrpcServerLifecycle implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(GrpcServerLifecycle.class);

    private final FindingsGrpcService findingsGrpcService;
    private final int port;
    private Server server;
    private volatile boolean running = false;

    public GrpcServerLifecycle(FindingsGrpcService findingsGrpcService,
                               @Value("${grpc.server.port:9090}") int port) {
        this.findingsGrpcService = findingsGrpcService;
        this.port = port;
    }

    @Override
    public void start() {
        try {
            server = ServerBuilder.forPort(port)
                    .addService(findingsGrpcService)
                    .build()
                    .start();
            running = true;
            log.info("gRPC ComplianceFindingsService started on port {}", port);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start gRPC server on port " + port, ex);
        }
    }

    @Override
    public void stop() {
        if (server != null) {
            log.info("Shutting down gRPC server on port {}", port);
            server.shutdown();
            try {
                if (!server.awaitTermination(5, TimeUnit.SECONDS)) {
                    server.shutdownNow();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                server.shutdownNow();
            }
        }
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
