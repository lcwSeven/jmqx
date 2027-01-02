import type {ReactNode} from 'react';
import Link from '@docusaurus/Link';
import Translate, {translate} from '@docusaurus/Translate';
import useBaseUrl from '@docusaurus/useBaseUrl';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import ThemedImage from '@theme/ThemedImage';
import Layout from '@theme/Layout';
import Tabs from '@theme/Tabs';
import TabItem from '@theme/TabItem';
import CodeBlock from '@theme/CodeBlock';
import Heading from '@theme/Heading';
import styles from './index.module.css';

function ArchitecturePreview(): ReactNode {
  const {i18n} = useDocusaurusContext();
  const isZh = i18n.currentLocale === 'zh-Hans';
  const lightSrc = useBaseUrl(isZh ? 'img/architecture-zh-light.svg' : 'img/architecture-light.svg');
  const darkSrc = useBaseUrl(isZh ? 'img/architecture-zh-dark.svg' : 'img/architecture-dark.svg');
  return (
    <div className={styles.archFrame}>
      <ThemedImage
        sources={{light: lightSrc, dark: darkSrc}}
        alt={translate({
          id: 'homepage.arch.alt',
          message: 'JMQX Core and Replicant distributed cluster architecture',
        })}
        className={styles.archImg}
      />
    </div>
  );
}

const VALUE_CARDS = [
  {
    titleId: 'homepage.val1.title',
    title: 'Low-Latency Java 25 Networking',
    descId: 'homepage.val1.desc',
    desc: 'Built on Java 25 LTS and Netty 4.2 native transports (io_uring, Epoll, KQueue) with ZGC and Compact Object Headers for predictable tail latency.',
  },
  {
    titleId: 'homepage.val2.title',
    title: 'Zero-Dependency Persistence',
    descId: 'homepage.val2.desc',
    desc: 'Embedded local storage persists offline queues, QoS 1/2 states, retained messages, wills, rules, and built-in users with no external database needed.',
  },
  {
    titleId: 'homepage.val3.title',
    title: 'Core / Replicant Clustering',
    descId: 'homepage.val3.desc',
    desc: 'Separates Multi-Raft state coordination (Core) from horizontally scalable connection nodes (Replicant) with direct peer-to-peer message forwarding.',
  },
  {
    titleId: 'homepage.val4.title',
    title: 'SQL Rules, Console & SPI',
    descId: 'homepage.val4.desc',
    desc: 'Includes hot-reloaded SQL rule routing (Kafka, JDBC, Webhook), an embedded web console with live log tracing, Prometheus metrics, and jmqx-spi.',
  },
];

const DOC_PILLARS = [
  {
    titleId: 'homepage.pillar1.title',
    title: '1. Introduction',
    descId: 'homepage.pillar1.desc',
    desc: 'Why JMQX, core architecture overview, and complete MQTT 3.1.1 & 5.0 capability matrix.',
    to: '/docs/introduction/overview',
  },
  {
    titleId: 'homepage.pillar2.title',
    title: '2. Quick Start',
    descId: 'homepage.pillar2.desc',
    desc: 'Download packages, run with Docker / Helm / Fat JAR, and connect Java, Python, or Node.js clients.',
    to: '/docs/quick-start/installation',
  },
  {
    titleId: 'homepage.pillar3.title',
    title: '3. Domain Model',
    descId: 'homepage.pillar3.desc',
    desc: 'Understand topics, shared subscriptions, retained messages, persistent sessions, and Core/Replicant topology.',
    to: '/docs/domain-model/overview',
  },
  {
    titleId: 'homepage.pillar4.title',
    title: '4. Features',
    descId: 'homepage.pillar4.desc',
    desc: 'Authentication chains, ACL & blacklist, SQL rule engine, data sinks, and custom SPI plugin development.',
    to: '/docs/features/authentication',
  },
  {
    titleId: 'homepage.pillar5.title',
    title: '5. Deployment & Operations',
    descId: 'homepage.pillar5.desc',
    desc: 'Multi-node clusters, TLS, Kubernetes & Helm, Prometheus/Grafana, live log tracing, and failure drills.',
    to: '/docs/deployment-and-ops/cluster-deployment',
  },
  {
    titleId: 'homepage.pillar6.title',
    title: '6. Best Practices & Reference',
    descId: 'homepage.pillar6.desc',
    desc: 'JVM & Linux tuning, capacity planning, reproducible benchmarks, and full YAML configuration reference.',
    to: '/docs/best-practices/configuration-reference',
  },
];

export default function Home(): ReactNode {
  return (
    <Layout
      title={translate({
        id: 'homepage.meta.title',
        message: 'Cloud-Native Distributed MQTT Broker',
      })}
      description={translate({
        id: 'homepage.meta.desc',
        message:
          'JMQX is an open-source distributed MQTT 3.1.1 & 5.0 broker built on Java 25 LTS and Netty 4.2 native transport.',
      })}>
      <header className={styles.hero}>
        <div className={styles.heroInner}>
          <Link className={styles.releasePill} to="/docs/quick-start/download">
            <span>v1.2.0 · Java 25 LTS · Apache 2.0</span>
          </Link>
          <Heading as="h1" className={styles.heroTitle}>
            <Translate id="homepage.hero.title.prefix">Cloud-native distributed </Translate>
            <span className={styles.heroAccent}>MQTT 3.1.1 &amp; 5.0</span>
            <Translate id="homepage.hero.title.suffix"> broker for Java teams</Translate>
          </Heading>
          <p className={styles.heroSubtitle}>
            <Translate id="homepage.hero.subtitle">
              Connect devices reliably over TCP, TLS, and WebSocket with zero-external-dependency persistence,
              Multi-Raft Core/Replicant clustering, built-in SQL rules, live tracing, and SPI extensibility.
            </Translate>
          </p>
          <div className={styles.heroActions}>
            <Link className="button button--primary button--lg" to="/docs/quick-start/installation">
              <Translate id="homepage.hero.ctaStart">Get Started</Translate>
            </Link>
            <Link className="button button--outline button--primary button--lg" to="/docs/introduction/overview">
              <Translate id="homepage.hero.ctaDocs">Read the Docs</Translate>
            </Link>
            <Link className="button button--secondary button--lg" to="/api">
              <Translate id="homepage.hero.ctaApi">REST API</Translate>
            </Link>
          </div>
          <ArchitecturePreview />
        </div>
      </header>

      <main>
        <section className={styles.section}>
          <div className={styles.sectionInner}>
            <div className={styles.sectionHeader}>
              <span className={styles.sectionKicker}>
                <Translate id="homepage.values.kicker">Core Capabilities</Translate>
              </span>
              <Heading as="h2" className={styles.sectionTitle}>
                <Translate id="homepage.values.title">Built for predictable scale and easy operations</Translate>
              </Heading>
              <p className={styles.sectionDesc}>
                <Translate id="homepage.values.desc">
                  Everything a Java platform team needs to run production IoT messaging without stitching together five separate systems.
                </Translate>
              </p>
            </div>
            <div className={styles.grid4}>
              {VALUE_CARDS.map((card) => (
                <div key={card.titleId} className={styles.card}>
                  <Heading as="h3" className={styles.cardTitle}>
                    <Translate id={card.titleId}>{card.title}</Translate>
                  </Heading>
                  <p className={styles.cardText}>
                    <Translate id={card.descId}>{card.desc}</Translate>
                  </p>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section className={`${styles.section} ${styles.sectionAlt}`}>
          <div className={styles.sectionInner}>
            <div className={styles.sectionHeader}>
              <span className={styles.sectionKicker}>
                <Translate id="homepage.bench.kicker">Verified Performance &amp; Interop</Translate>
              </span>
              <Heading as="h2" className={styles.sectionTitle}>
                <Translate id="homepage.bench.title">Measured numbers, real third-party clients</Translate>
              </Heading>
            </div>
            <div className={styles.metricsGrid}>
              <div className={styles.metricCard}>
                <div className={styles.metricValue}>49,692/s</div>
                <div className={styles.metricLabel}>
                  <Translate id="homepage.metric1.label">QoS 0 Fan-Out Delivery</Translate>
                </div>
                <div className={styles.metricMeta}>3.87 ms P50 · 11.23 ms P99</div>
              </div>
              <div className={styles.metricCard}>
                <div className={styles.metricValue}>14,907/s</div>
                <div className={styles.metricLabel}>
                  <Translate id="homepage.metric2.label">QoS 1 Persistent (balanced)</Translate>
                </div>
                <div className={styles.metricMeta}>6.17 ms P50 · 11.92 ms P99 · 0 errors</div>
              </div>
              <div className={styles.metricCard}>
                <div className={styles.metricValue}>10,000</div>
                <div className={styles.metricLabel}>
                  <Translate id="homepage.metric3.label">Concurrent Connections</Translate>
                </div>
                <div className={styles.metricMeta}>354 MiB RSS · ~36 KiB/conn · ZGC</div>
              </div>
            </div>
            <p className={styles.interopLine}>
              <Translate id="homepage.interop.line">
                Continuously verified in CI against Eclipse Paho v3/v5, Node.js MQTT.js, Mosquitto CLI, and real Redis / PostgreSQL / Kafka Testcontainers.
              </Translate>{' '}
              <Link to="/docs/best-practices/benchmarks-and-tuning">
                <Translate id="homepage.interop.link">See reproducible benchmarks →</Translate>
              </Link>
            </p>
          </div>
        </section>

        <section className={styles.section}>
          <div className={styles.sectionInner}>
            <div className={styles.sectionHeader}>
              <span className={styles.sectionKicker}>
                <Translate id="homepage.qs.kicker">Quick Start</Translate>
              </span>
              <Heading as="h2" className={styles.sectionTitle}>
                <Translate id="homepage.qs.title">Up and running in 30 seconds</Translate>
              </Heading>
            </div>
            <div className={styles.quickStartBox}>
              <Tabs>
                <TabItem value="docker" label="Docker" default>
                  <CodeBlock language="bash">
                    {`docker run -d --name jmqx \\
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -v jmqx-data:/opt/jmqx/data \\
  ghcr.io/lcwseven/jmqx:1.2.0
docker logs jmqx | grep -i password`}
                  </CodeBlock>
                </TabItem>
                <TabItem value="helm" label="Helm (Kubernetes)">
                  <CodeBlock language="bash">
                    {`helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx \\
  --version 1.2.0 -n jmqx --create-namespace \\
  --set serviceMonitor.enabled=true`}
                  </CodeBlock>
                </TabItem>
                <TabItem value="jar" label="Fat JAR (JDK 25)">
                  <CodeBlock language="bash">
                    {`curl -LO https://github.com/lcwSeven/jmqx/releases/download/v1.2.0/jmqx-v1.2.0.tar.gz
tar -xzf jmqx-v1.2.0.tar.gz && cd jmqx-v1.2.0
java -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -jar jmqx-app.jar`}
                  </CodeBlock>
                </TabItem>
              </Tabs>
            </div>
          </div>
        </section>

        <section className={`${styles.section} ${styles.sectionAlt}`}>
          <div className={styles.sectionInner}>
            <div className={styles.sectionHeader}>
              <span className={styles.sectionKicker}>
                <Translate id="homepage.docs.kicker">Documentation</Translate>
              </span>
              <Heading as="h2" className={styles.sectionTitle}>
                <Translate id="homepage.docs.title">Explore the six documentation pillars</Translate>
              </Heading>
            </div>
            <div className={styles.docsGrid}>
              {DOC_PILLARS.map((pillar) => (
                <Link key={pillar.to} className={styles.docCard} to={pillar.to}>
                  <Heading as="h3" className={styles.docCardTitle}>
                    <Translate id={pillar.titleId}>{pillar.title}</Translate>
                  </Heading>
                  <p className={styles.docCardDesc}>
                    <Translate id={pillar.descId}>{pillar.desc}</Translate>
                  </p>
                  <span className={styles.docCardLink}>
                    <Translate id="homepage.docs.readMore">Open section →</Translate>
                  </span>
                </Link>
              ))}
            </div>
          </div>
        </section>
      </main>
    </Layout>
  );
}
