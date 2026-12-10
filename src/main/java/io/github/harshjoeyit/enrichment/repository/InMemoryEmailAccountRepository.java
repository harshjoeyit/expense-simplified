package io.github.harshjoeyit.enrichment.repository;

import io.github.harshjoeyit.enrichment.model.EmailAccount;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
@ConditionalOnProperty(name = "app.persistence", havingValue = "in-memory")
public class InMemoryEmailAccountRepository implements EmailAccountRepository {

    private final Map<Long, EmailAccount> store = new ConcurrentHashMap<>();
    private final AtomicLong idGenerator = new AtomicLong(1);

    @Override
    public List<EmailAccount> findAll() {
        return store.values().stream()
                .sorted(Comparator.comparing(EmailAccount::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public List<EmailAccount> findEnabled() {
        return store.values().stream()
                .filter(EmailAccount::enabled)
                .sorted(Comparator.comparing(EmailAccount::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public Optional<EmailAccount> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public Optional<EmailAccount> findByName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return store.values().stream()
                .filter(a -> a.name().equalsIgnoreCase(name.trim()))
                .findFirst();
    }

    @Override
    public EmailAccount save(EmailAccount account) {
        long id = idGenerator.getAndIncrement();
        LocalDateTime now = LocalDateTime.now();
        EmailAccount saved = account.withIdAndTimestamps(id, now, now);
        store.put(id, saved);
        return saved;
    }

    @Override
    public EmailAccount update(EmailAccount account) {
        EmailAccount existing = store.get(account.id());
        LocalDateTime createdAt = existing != null ? existing.createdAt() : LocalDateTime.now();
        EmailAccount updated = account.withIdAndTimestamps(account.id(), createdAt, LocalDateTime.now());
        store.put(account.id(), updated);
        return updated;
    }

    @Override
    public void deleteById(Long id) {
        if (id != null) {
            store.remove(id);
        }
    }

    public void clear() {
        store.clear();
        idGenerator.set(1);
    }
}
