package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.*;

@Service
public class PdfWatcherService implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(PdfWatcherService.class);

    private final RagIngestionService ingestion;
    private final RagConfigData ragConfig;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    private volatile boolean running = false;
    private WatchService watchService;

    public PdfWatcherService(RagIngestionService ingestion, RagConfigData ragConfig) {
        this.ingestion = ingestion;
        this.ragConfig = ragConfig;
    }

    @Override
    public boolean isAutoStartup() {
        return ragConfig.getPdf().isWatchEnabled();
    }

    @Override
    public void start() {
        if (running) return;
        try {
            Path dir = resolveWatchedDir();
            if (dir != null && Files.exists(dir)) {
                log.info("Inițializare PDF Watcher pentru directorul: {}", dir.toAbsolutePath());
                this.watchService = dir.getFileSystem().newWatchService();
                dir.register(watchService,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY);

                // Bucla de evenimente WatchService
                scheduler.execute(this::watchLoop);
            }

            // Polling periodic de rezervă la fiecare 10 secunde (garantează detecția în Docker bind mounts)
            scheduler.scheduleWithFixedDelay(() -> {
                try {
                    ingestion.syncNow();
                } catch (Exception e) {
                    log.debug("Polling sync interval: {}", e.getMessage());
                }
            }, 10, 10, TimeUnit.SECONDS);

            running = true;
            log.info("PDF Watcher și Poller dinamic pornite cu succes.");
        } catch (Exception e) {
            log.warn("Watcher-ul de fișiere nu a putut fi inițializat direct pe director (se va baza pe sync): {}", e.getMessage());
            // Păstrăm totuși scheduler-ul de sincronizare
            scheduler.scheduleWithFixedDelay(() -> {
                try {
                    ingestion.syncNow();
                } catch (Exception ex) {
                    log.debug("Polling sync interval: {}", ex.getMessage());
                }
            }, 10, 10, TimeUnit.SECONDS);
            running = true;
        }
    }

    private void watchLoop() {
        while (running && watchService != null) {
            try {
                WatchKey key = watchService.take();
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) continue;

                    Path filename = (Path) event.context();
                    if (filename.toString().toLowerCase().endsWith(".pdf")) {
                        log.info("Eveniment folder PDF detectat: {} ({})", filename, kind.name());
                        // Debounce scurt de 500ms înainte de citire completă
                        scheduler.schedule(() -> ingestion.syncNow(), 500, TimeUnit.MILLISECONDS);
                    }
                }
                boolean valid = key.reset();
                if (!valid) break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException e) {
                break;
            } catch (Exception e) {
                log.error("Eroare în bucla PDF Watcher: {}", e.getMessage());
            }
        }
    }

    private Path resolveWatchedDir() {
        String configuredPath = ragConfig.getPdf().getPath();
        if (configuredPath == null || configuredPath.isBlank()) return null;
        String pattern = configuredPath.replaceFirst("^file:", "").replace('\\', '/');
        int glob = pattern.indexOf('*');
        int question = pattern.indexOf('?');
        if (glob < 0 || (question >= 0 && question < glob)) glob = question;
        String directoryName = glob >= 0 ? pattern.substring(0, pattern.lastIndexOf('/', glob)) : pattern;
        if (directoryName.isBlank()) directoryName = ".";
        return Paths.get(directoryName);
    }

    @Override
    public void stop() {
        running = false;
        if (watchService != null) {
            try { watchService.close(); } catch (IOException ignored) {}
        }
        scheduler.shutdownNow();
        log.info("PDF Watcher oprit.");
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
