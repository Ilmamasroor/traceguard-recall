package ai.traceguard.spring;

import ai.traceguard.adapter.KeyFolder;
import ai.traceguard.core.Db;
import ai.traceguard.log.LogService;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("log")
public class LogConfiguration {
    @Bean LogService logService(DataSource dataSource, TraceGuardProperties p) {
        Db db = new Db(dataSource);
        db.createSchema("/log-schema.sql");
        KeyFolder keys = new KeyFolder(Path.of(p.keysDir()));
        return new LogService(db, keys.privateKey("log"), keys.orgKeys());
    }
}
