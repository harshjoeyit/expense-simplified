package io.github.harshjoeyit.enrichment.service;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.Statement;
import io.github.harshjoeyit.core.repository.StatementRepository;
import io.github.harshjoeyit.core.repository.TransactionRepository;
import io.github.harshjoeyit.enrichment.client.ImapEmailReader;
import io.github.harshjoeyit.enrichment.matcher.TransactionReceiptMatcher;
import io.github.harshjoeyit.enrichment.model.EmailAccount;
import io.github.harshjoeyit.enrichment.model.EnrichmentStatus;
import io.github.harshjoeyit.enrichment.model.OrderReceipt;
import io.github.harshjoeyit.enrichment.model.TransactionItem;
import io.github.harshjoeyit.enrichment.repository.EmailAccountRepository;
import io.github.harshjoeyit.enrichment.repository.TransactionItemRepository;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import io.github.harshjoeyit.settings.service.SettingsService;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FolderNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class EnrichmentService {

    public static final int DEFAULT_SEARCH_DAYS_BEFORE = 2;
    public static final int DEFAULT_SEARCH_DAYS_AFTER = 1;
    private static final String INTERRUPTED_ERROR_MESSAGE = "Previous enrichment was interrupted";
    private static final List<Map.Entry<String, String>> WRAPPED_CAUSE_MESSAGES = List.of(
            Map.entry("sockettimeoutexception", "Email connection timed out"),
            Map.entry("read timed out", "Email connection timed out"),
            Map.entry("connect timed out", "Email connection timed out"),
            Map.entry("authenticationfailedexception", "Email authentication failed"),
            Map.entry("unknownhostexception", "Email server host not found"),
            Map.entry("connectexception", "Could not connect to email server"),
            Map.entry("connection refused", "Could not connect to email server")
    );

    private final EmailAccountRepository emailAccountRepository;
    private final SettingsService settingsService;
    private final ImapEmailReader emailReader;
    private final TransactionReceiptMatcher matcher;
    private final TransactionItemRepository itemRepository;
    private final TransactionRepository transactionRepository;
    private final StatementRepository statementRepository;
    private final int searchDaysBefore = DEFAULT_SEARCH_DAYS_BEFORE;
    private final int searchDaysAfter = DEFAULT_SEARCH_DAYS_AFTER;

    private final Map<Long, CompletableFuture<Void>> activeJobs = new ConcurrentHashMap<>();
    private final Set<Long> dismissedFailures = ConcurrentHashMap.newKeySet();

    public EnrichmentService(
            EmailAccountRepository emailAccountRepository,
            SettingsService settingsService,
            ImapEmailReader emailReader,
            TransactionReceiptMatcher matcher,
            TransactionItemRepository itemRepository,
            TransactionRepository transactionRepository,
            StatementRepository statementRepository
    ) {
        this.emailAccountRepository = Objects.requireNonNull(emailAccountRepository, "emailAccountRepository must not be null");
        this.settingsService = Objects.requireNonNull(settingsService, "settingsService must not be null");
        this.emailReader = emailReader;
        this.matcher = matcher;
        this.itemRepository = itemRepository;
        this.transactionRepository = transactionRepository;
        this.statementRepository = Objects.requireNonNull(statementRepository, "statementRepository must not be null");
    }

    public boolean isEnabled() {
        boolean globallyEnabled = settingsService.getSetting(AppSettingKey.EMAIL_ENRICHMENT_ENABLED)
                .map(Boolean::parseBoolean)
                .orElse(true);
        return globallyEnabled && !emailAccountRepository.findEnabled().isEmpty();
    }

    public EnrichmentStatus getStatus(Long statementId) {
        if (statementId == null) {
            return EnrichmentStatus.NOT_STARTED;
        }
        return statementRepository.findById(statementId)
                .map(stmt -> {
                    EnrichmentStatus status = stmt.enrichmentStatus() != null
                            ? stmt.enrichmentStatus()
                            : EnrichmentStatus.NOT_STARTED;

                    // App crashed, closed before enrichment could complete
                    if (status == EnrichmentStatus.IN_PROGRESS && !activeJobs.containsKey(statementId)) {
                        statementRepository.updateEnrichmentStatus(
                                statementId, EnrichmentStatus.FAILED, INTERRUPTED_ERROR_MESSAGE
                        );
                        return EnrichmentStatus.FAILED;
                    }
                    return status;
                })
                .orElse(EnrichmentStatus.NOT_STARTED);
    }

    public String getErrorMessage(Long statementId) {
        if (statementId == null) {
            return null;
        }
        return statementRepository.findById(statementId)
                .map(Statement::enrichmentError)
                .orElse(null);
    }

    public void dismissFailure(Long statementId) {
        if (statementId != null) {
            dismissedFailures.add(statementId);
        }
    }

    public boolean isFailureDismissed(Long statementId) {
        return statementId != null && dismissedFailures.contains(statementId);
    }

    public CompletableFuture<Void> enrichStatementAsync(Long statementId) {
        if (statementId == null) {
            return CompletableFuture.completedFuture(null);
        }

        if (!isEnabled()) {
            log.debug("Email enrichment plugin is disabled or unconfigured, skipping for statement [{}]", statementId);
            statementRepository.updateEnrichmentStatus(statementId, EnrichmentStatus.NOT_STARTED, null);
            return CompletableFuture.completedFuture(null);
        }

        CompletableFuture<Void> jobFuture = new CompletableFuture<>();
        activeJobs.put(statementId, jobFuture);
        dismissedFailures.remove(statementId);
        statementRepository.updateEnrichmentStatus(statementId, EnrichmentStatus.IN_PROGRESS, null);
        log.info("Starting asynchronous email enrichment for statement [{}]", statementId);

        CompletableFuture.runAsync(() -> {
            try {
                List<NormalizedTransaction> txns = transactionRepository.findByStatementId(statementId);
                if (txns.isEmpty()) {
                    log.info("No transactions found for statement [{}], enrichment marked COMPLETED", statementId);
                    statementRepository.updateEnrichmentStatus(statementId, EnrichmentStatus.COMPLETED, null);
                    return;
                }

                LocalDate minDate = txns.stream()
                        .map(NormalizedTransaction::getDatetime)
                        .filter(Objects::nonNull)
                        .map(LocalDateTime::toLocalDate)
                        .min(LocalDate::compareTo)
                        .orElse(LocalDate.now());

                LocalDate maxDate = txns.stream()
                        .map(NormalizedTransaction::getDatetime)
                        .filter(Objects::nonNull)
                        .map(LocalDateTime::toLocalDate)
                        .max(LocalDate::compareTo)
                        .orElse(LocalDate.now());

                LocalDate searchStart = minDate.minusDays(searchDaysBefore);
                LocalDate searchEnd = maxDate.plusDays(searchDaysAfter);

                List<OrderReceipt> allReceipts = new ArrayList<>();
                for (EmailAccount account : emailAccountRepository.findEnabled()) {
                    try {
                        List<OrderReceipt> receipts = emailReader.fetchReceipts(account, searchStart, searchEnd);
                        allReceipts.addAll(receipts);
                    } catch (Exception e) {
                        log.warn("Failed fetching receipts from account [{}]: {}", account.name(), e.getMessage());
                        throw e;
                    }
                }

                Map<Long, List<TransactionItem>> matched = matcher.match(txns, allReceipts);

                for (Map.Entry<Long, List<TransactionItem>> entry : matched.entrySet()) {
                    itemRepository.deleteByTransactionId(entry.getKey());
                    itemRepository.saveAll(entry.getValue());
                }

                statementRepository.updateEnrichmentStatus(statementId, EnrichmentStatus.COMPLETED, null);
                log.info("Email enrichment successfully COMPLETED for statement [{}]: enriched {} transactions",
                        statementId, matched.size());

            } catch (Exception e) {
                String message = extractErrorMessage(e);
                log.error("Email enrichment FAILED for statement [{}]: {}", statementId, message, e);
                statementRepository.updateEnrichmentStatus(statementId, EnrichmentStatus.FAILED, message);
            } finally {
                activeJobs.remove(statementId, jobFuture);
                jobFuture.complete(null);
            }
        });

        return jobFuture;
    }

    public CompletableFuture<Void> retryEnrichment(Long statementId) {
        if (statementId == null) {
            return CompletableFuture.completedFuture(null);
        }
        dismissedFailures.remove(statementId);
        return enrichStatementAsync(statementId);
    }

    public List<TransactionItem> getItemsForTransaction(Long transactionId) {
        if (transactionId == null) {
            return Collections.emptyList();
        }
        return itemRepository.findByTransactionId(transactionId);
    }

    private String extractErrorMessage(Throwable error) {
        Throwable current = error;
        String deepestMessage = null;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        while (current != null && seen.add(current)) {
            if (current instanceof SocketTimeoutException) {
                return "Email connection timed out";
            }
            if (current instanceof AuthenticationFailedException) {
                return "Email authentication failed";
            }
            if (current instanceof UnknownHostException) {
                return "Email server host not found";
            }
            if (current instanceof ConnectException) {
                return "Could not connect to email server";
            }
            if (current instanceof FolderNotFoundException) {
                return "Configured email folder not found";
            }
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                deepestMessage = current.getMessage();
            }
            current = current.getCause();
        }

        if (deepestMessage != null) {
            // Angus Mail sometimes embeds socket/auth exception names inside ConnectionException text without a cause
            String lower = deepestMessage.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> entry : WRAPPED_CAUSE_MESSAGES) {
                if (lower.contains(entry.getKey())) {
                    return entry.getValue();
                }
            }
            return deepestMessage;
        }
        return "Email enrichment failed";
    }
}
