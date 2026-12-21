package com.eriksonwilliam.revolvingcredit.customer.infrastructure;

import com.eriksonwilliam.revolvingcredit.OwnerAuthorization;
import com.eriksonwilliam.revolvingcredit.customer.application.CustomerRepository;
import com.eriksonwilliam.revolvingcredit.customer.application.DuplicateCustomerException;
import com.eriksonwilliam.revolvingcredit.customer.domain.Customer;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerId;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerName;
import com.eriksonwilliam.revolvingcredit.customer.domain.CustomerStatus;
import com.eriksonwilliam.revolvingcredit.customer.domain.EmailAddress;
import com.eriksonwilliam.revolvingcredit.customer.domain.IdentityDocument;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Adapter PostgreSQL da porta {@link CustomerRepository}, com SQL parametrizado.
 *
 * <p>A unicidade de e-mail e documento é garantida pelas constraints da tabela,
 * não por consulta prévia: consulta e insert separados deixariam uma janela de
 * corrida entre duas criações simultâneas.
 */
class JdbcCustomerRepository implements CustomerRepository, OwnerAuthorization {

    private final JdbcClient jdbc;

    JdbcCustomerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(Customer customer, String ownerSubject) {
        try {
            jdbc.sql("""
                    insert into customer
                        (id, name, email, document_country, document_number, status, created_at, updated_at,
                         owner_subject)
                    values
                        (:id, :name, :email, :documentCountry, :documentNumber, :status, :createdAt, :updatedAt,
                         :ownerSubject)
                    """)
                    .param("id", customer.id().value())
                    .param("name", customer.name().value())
                    .param("email", customer.email().value())
                    .param("documentCountry", customer.document().country())
                    .param("documentNumber", customer.document().number())
                    .param("status", customer.status().name())
                    .param("createdAt", Timestamp.from(customer.createdAt()))
                    .param("updatedAt", Timestamp.from(customer.updatedAt()))
                    .param("ownerSubject", ownerSubject)
                    .update();
        } catch (DuplicateKeyException duplicate) {
            throw new DuplicateCustomerException(duplicate);
        }
    }

    @Override
    public boolean owns(UUID customerId, String ownerSubject) {
        return jdbc.sql("select count(*) from customer where id = :id and owner_subject = :ownerSubject")
                .param("id", customerId)
                .param("ownerSubject", ownerSubject)
                .query(Long.class)
                .single() == 1;
    }

    @Override
    public Optional<Customer> findById(CustomerId id) {
        return jdbc.sql("""
                select id, name, email, document_country, document_number, status, created_at, updated_at
                from customer
                where id = :id
                """)
                .param("id", id.value())
                .query(JdbcCustomerRepository::toCustomer)
                .optional();
    }

    private static Customer toCustomer(ResultSet row, int rowNumber) throws SQLException {
        return Customer.restore(
                new CustomerId(row.getObject("id", UUID.class)),
                new CustomerName(row.getString("name")),
                new EmailAddress(row.getString("email")),
                new IdentityDocument(row.getString("document_country"), row.getString("document_number")),
                CustomerStatus.valueOf(row.getString("status")),
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }
}
