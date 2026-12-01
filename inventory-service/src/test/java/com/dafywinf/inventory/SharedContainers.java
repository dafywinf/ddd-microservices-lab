package com.dafywinf.inventory;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.redpanda.RedpandaContainer;

/**
 * The Mongo and Redpanda containers shared by every integration test. A test class implements this interface and
 * Spring Boot builds the Mongo and Kafka connection details from the {@link ServiceConnection} fields, so no test
 * sets a URI or bootstrap servers itself.
 * <p>
 * The containers start once per test run, in parallel, the first time a field is read. They are not Spring beans,
 * so closing a test's application context never stops them; Testcontainers removes them when the JVM exits.
 * {@link MongoDBContainer#withReplicaSet()} starts a single-node replica set and waits until it is primary.
 * <p>
 * Each test class also carries {@code @DirtiesContext}: a cached context would keep its Kafka listener and outbox
 * poller running against these shared containers while the next class runs.
 */
interface SharedContainers {

    @ServiceConnection
    MongoDBContainer MONGO = Started.MONGO;

    @ServiceConnection
    RedpandaContainer REDPANDA = Started.REDPANDA;

    final class Started {

        // Transactions need a replica set; Testcontainers 2.x only starts one when asked
        static final MongoDBContainer MONGO = new MongoDBContainer(TestImages.MONGO).withReplicaSet();
        static final RedpandaContainer REDPANDA = new RedpandaContainer(TestImages.REDPANDA);

        static {
            Startables.deepStart(MONGO, REDPANDA).join();
        }

        private Started() {
        }
    }
}
