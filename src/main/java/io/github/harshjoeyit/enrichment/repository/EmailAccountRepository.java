package io.github.harshjoeyit.enrichment.repository;

import io.github.harshjoeyit.enrichment.model.EmailAccount;

import java.util.List;
import java.util.Optional;

public interface EmailAccountRepository {

    List<EmailAccount> findAll();

    List<EmailAccount> findEnabled();

    Optional<EmailAccount> findById(Long id);

    Optional<EmailAccount> findByName(String name);

    EmailAccount save(EmailAccount account);

    EmailAccount update(EmailAccount account);

    void deleteById(Long id);
}
