package sn.gouv.mfp.workflow.service.document;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Branchement du document final (FRM-06). */
@Configuration
@EnableConfigurationProperties(DocumentProperties.class)
public class DocumentConfig {
}
