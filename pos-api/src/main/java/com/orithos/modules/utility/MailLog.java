package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** Maps to table mail_log. */
@Data
public class MailLog {
    @Schema(description = "Mail log identifier.", example = "501")
    private Long id;
    @Schema(description = "Recipient email address.", example = "customer@example.com")
    private String recipient;
    @Schema(description = "Email subject.")
    private String subject;
    @Schema(description = "Delivery status.", example = "SENT")
    private String status;
    @Schema(description = "Timestamp when the email was sent.")
    private LocalDateTime sentAt;
}
