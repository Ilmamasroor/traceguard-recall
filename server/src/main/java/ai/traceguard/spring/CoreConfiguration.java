package ai.traceguard.spring;

import ai.traceguard.adapter.GitHubCommitStatus;
import ai.traceguard.adapter.HttpTransparencyLog;
import ai.traceguard.adapter.KeyFolder;
import ai.traceguard.adapter.OpaMergePolicy;
import ai.traceguard.adapter.RuleRiskClassifier;
import ai.traceguard.core.AdvisoryService;
import ai.traceguard.core.CaptureService;
import ai.traceguard.core.CoreConfig;
import ai.traceguard.core.Db;
import ai.traceguard.core.GateService;
import ai.traceguard.core.InfluenceMapper;
import ai.traceguard.core.Ports.RiskClassifier;
import ai.traceguard.core.RecallService;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Wires the plain Java services together for one organisation's Core. */
@Configuration
@Profile("core")
public class CoreConfiguration {

    @Bean CoreConfig coreConfig(TraceGuardProperties p) {
        KeyFolder keys = new KeyFolder(Path.of(p.keysDir()));
        return new CoreConfig(p.orgId(), keys.privateKey(p.orgId()), keys.orgKeys(), p.threshold(), keys.logKey(), p.adminToken());
    }

    @Bean Db db(DataSource dataSource) {
        Db db = new Db(dataSource);
        db.createSchema("/core-schema.sql");
        return db;
    }

    @Bean(destroyMethod = "close") ExecutorService background() { return Executors.newVirtualThreadPerTaskExecutor(); }

    @Bean RiskClassifier riskClassifier(ObjectProvider<ChatModel> model) {
        RuleRiskClassifier rules = new RuleRiskClassifier();
        ChatModel chat = model.getIfAvailable();
        return chat == null ? rules : new SpringAiRiskClassifier(chat, rules);
    }

    @Bean CaptureService captureService(Db db, CoreConfig config, RiskClassifier classifier, ExecutorService background) {
        return new CaptureService(db, config.orgId(), classifier, background);
    }

    @Bean RecallService recallService(Db db) { return new RecallService(db); }

    @Bean InfluenceMapper influenceMapper(Db db, CaptureService capture, RecallService recall) {
        return new InfluenceMapper(db, capture, recall);
    }

    @Bean GateService gateService(Db db, CoreConfig config, CaptureService capture, TraceGuardProperties p) {
        return new GateService(db, config.orgId(), capture, new OpaMergePolicy(p.opaUrl()),
                new GitHubCommitStatus(p.githubApiUrl(), p.githubToken()));
    }

    @Bean AdvisoryService advisoryService(Db db, CoreConfig config, RecallService recall, TraceGuardProperties p) {
        return new AdvisoryService(db, config, recall, new HttpTransparencyLog(p.logUrl()));
    }
}
