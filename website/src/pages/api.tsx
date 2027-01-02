import type {ReactNode} from 'react';
import {translate} from '@docusaurus/Translate';
import Layout from '@theme/Layout';
import OpenApiViewer from '@site/src/components/OpenApiViewer';

export default function ApiPage(): ReactNode {
  return (
    <Layout
      title={translate({
        id: 'api.meta.title',
        message: 'REST API Explorer',
      })}
      description={translate({
        id: 'api.meta.desc',
        message: 'Interactive OpenAPI 3.0.3 reference for the JMQX Admin & Observability API.',
      })}>
      <main>
        <OpenApiViewer />
      </main>
    </Layout>
  );
}
