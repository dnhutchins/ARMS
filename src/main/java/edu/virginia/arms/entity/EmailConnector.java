package edu.virginia.arms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.*;

/**
 * SMTP email connector for sending campaign emails, admin emails,
 * password reset emails, automated reports, etc.
 */
@Entity
@Table(name = "arms_connector_email")
@DiscriminatorValue("EMAIL")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmailConnector extends Connector {

    @Column(name = "smtp_host", nullable = false, length = 500)
    private String smtpHost;

    @Column(name = "smtp_port")
    @Builder.Default
    private Integer smtpPort = 587;

    @Column(name = "smtp_tls")
    @Builder.Default
    private Boolean smtpTls = true;

    @Column(name = "from_address", length = 255)
    private String fromAddress;

    @Column(name = "from_name", length = 255)
    private String fromName;

    @Column(name = "username", length = 255)
    private String username;

    /**
     * Encrypted SMTP password. Encrypted at rest via Jasypt.
     */
    @Column(name = "password_encrypted", length = 1000)
    private String passwordEncrypted;

    // Subtype-specific getters/setters
    public String getSmtpHost() { return smtpHost; }
    public void setSmtpHost(String smtpHost) { this.smtpHost = smtpHost; }

    public Integer getSmtpPort() { return smtpPort; }
    public void setSmtpPort(Integer smtpPort) { this.smtpPort = smtpPort; }

    public Boolean getSmtpTls() { return smtpTls; }
    public void setSmtpTls(Boolean smtpTls) { this.smtpTls = smtpTls; }

    public String getFromAddress() { return fromAddress; }
    public void setFromAddress(String fromAddress) { this.fromAddress = fromAddress; }

    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    @JsonIgnore
    public String getPasswordEncrypted() { return passwordEncrypted; }
    public void setPasswordEncrypted(String passwordEncrypted) { this.passwordEncrypted = passwordEncrypted; }

    @Override
    public String getConnectorType() {
        return "EMAIL";
    }

    public static EmailConnectorBuilder builder() {
        return new EmailConnectorBuilder();
    }

    public static class EmailConnectorBuilder {
        private String name;
        private Map<String, Object> credentials;
        private Map<String, Object> config;
        private Boolean active;
        private Connector.Status status;
        private String description;
        private String smtpHost;
        private Integer smtpPort;
        private Boolean smtpTls;
        private String fromAddress;
        private String fromName;
        private String username;
        private String passwordEncrypted;

        EmailConnectorBuilder() {
        }

        public EmailConnectorBuilder name(String name) { this.name = name; return this; }
        public EmailConnectorBuilder credentials(Map<String, Object> credentials) { this.credentials = credentials; return this; }
        public EmailConnectorBuilder config(Map<String, Object> config) { this.config = config; return this; }
        public EmailConnectorBuilder active(Boolean active) { this.active = active; return this; }
        public EmailConnectorBuilder status(Connector.Status status) { this.status = status; return this; }
        public EmailConnectorBuilder description(String description) { this.description = description; return this; }

        public EmailConnectorBuilder smtpHost(String smtpHost) { this.smtpHost = smtpHost; return this; }
        public EmailConnectorBuilder smtpPort(Integer smtpPort) { this.smtpPort = smtpPort; return this; }
        public EmailConnectorBuilder smtpTls(Boolean smtpTls) { this.smtpTls = smtpTls; return this; }
        public EmailConnectorBuilder fromAddress(String fromAddress) { this.fromAddress = fromAddress; return this; }
        public EmailConnectorBuilder fromName(String fromName) { this.fromName = fromName; return this; }
        public EmailConnectorBuilder username(String username) { this.username = username; return this; }
        public EmailConnectorBuilder passwordEncrypted(String passwordEncrypted) { this.passwordEncrypted = passwordEncrypted; return this; }

        public EmailConnector build() {
            EmailConnector connector = new EmailConnector();
            connector.setId(null);
            connector.setCreatedAt(null);
            connector.setUpdatedAt(null);
            connector.setDeletedAt(null);
            connector.setName(name);
            connector.setCredentials(credentials != null ? credentials : new HashMap<>());
            connector.setConfig(config != null ? config : new HashMap<>());
            connector.setActive(active != null ? active : true);
            connector.setStatus(status != null ? status : Connector.Status.ACTIVE);
            connector.setDescription(description);
            connector.setSmtpHost(smtpHost);
            connector.setSmtpPort(smtpPort);
            connector.setSmtpTls(smtpTls);
            connector.setFromAddress(fromAddress);
            connector.setFromName(fromName);
            connector.setUsername(username);
            connector.setPasswordEncrypted(passwordEncrypted);
            return connector;
        }
    }
}
