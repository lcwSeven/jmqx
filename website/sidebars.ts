import type {SidebarsConfig} from '@docusaurus/plugin-content-docs';

const sidebars: SidebarsConfig = {
  docsSidebar: [
    {
      type: 'category',
      label: 'Introduction',
      collapsed: false,
      items: [
        'introduction/overview',
        'introduction/protocol-support',
        'introduction/release-and-upgrade',
      ],
    },
    {
      type: 'category',
      label: 'Quick Start',
      collapsed: false,
      items: [
        'quick-start/download',
        'quick-start/installation',
        'quick-start/connect-clients',
        'quick-start/end-to-end-tutorial',
      ],
    },
    {
      type: 'category',
      label: 'Domain Model',
      collapsed: false,
      items: [
        'domain-model/overview',
        'domain-model/client-and-session',
        'domain-model/topic-and-subscription',
        'domain-model/message-and-qos',
        'domain-model/cluster-topology',
      ],
    },
    {
      type: 'category',
      label: 'Features',
      collapsed: false,
      items: [
        'features/shared-subscriptions',
        'features/retained-and-will',
        'features/persistence-and-durability',
        'features/authentication',
        'features/authorization',
        'features/rate-limiting-and-flow-control',
        'features/rule-engine',
        'features/data-integration',
        'features/spi-plugins',
      ],
    },
    {
      type: 'category',
      label: 'Deployment & Operations',
      collapsed: false,
      items: [
        'deployment-and-ops/cluster-deployment',
        'deployment-and-ops/tls-and-load-balancing',
        'deployment-and-ops/kubernetes-and-helm',
        'deployment-and-ops/admin-console',
        'deployment-and-ops/observability-and-tracing',
        'deployment-and-ops/failure-drills',
      ],
    },
    {
      type: 'category',
      label: 'Best Practices & Reference',
      collapsed: false,
      items: [
        'best-practices/client-best-practices',
        'best-practices/benchmarks-and-tuning',
        'best-practices/configuration-reference',
        'best-practices/developer-and-contributing',
        {
          type: 'link',
          label: 'REST API Reference',
          href: '/api',
        },
      ],
    },
  ],
};

export default sidebars;
