package edu.devcheck.server.persistence;

import edu.devcheck.server.support.ServerConfig;
import jakarta.enterprise.context.ApplicationScoped;

import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.sql.DataSource;

/**
 * Resolves the operational JDBC DataSource from Jakarta EE JNDI (or test override).
 */
@ApplicationScoped
public class DataSourceProvider {
    private volatile DataSource overrideDataSource;

    public DataSourceProvider() {
    }

    public DataSourceProvider(DataSource overrideDataSource) {
        this.overrideDataSource = overrideDataSource;
    }

    public void setOverrideDataSource(DataSource overrideDataSource) {
        this.overrideDataSource = overrideDataSource;
    }

    public DataSource resolve() throws NamingException {
        DataSource local = this.overrideDataSource;
        if (local != null) {
            return local;
        }
        String jndi = ServerConfig.datasourceJndi();
        Object lookedUp = InitialContext.doLookup(jndi);
        return (DataSource) lookedUp;
    }
}
