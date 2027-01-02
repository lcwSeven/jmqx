import type {ComponentType, ReactNode} from 'react';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import {INTRO_DIAGRAMS} from './diagrams/intro';
import {QUICKSTART_DIAGRAMS} from './diagrams/quickstart';
import {DOMAIN_DIAGRAMS} from './diagrams/domain';
import {FEATURES_DIAGRAMS} from './diagrams/features';
import {OPS_DIAGRAMS} from './diagrams/ops';
import {BEST_PRACTICES_DIAGRAMS} from './diagrams/bestPractices';

export type DiagramComponent = ComponentType<{isZh: boolean}>;

export const DIAGRAM_REGISTRY: Record<string, DiagramComponent> = {
  ...INTRO_DIAGRAMS,
  ...QUICKSTART_DIAGRAMS,
  ...DOMAIN_DIAGRAMS,
  ...FEATURES_DIAGRAMS,
  ...OPS_DIAGRAMS,
  ...BEST_PRACTICES_DIAGRAMS,
};

export interface DocDiagramProps {
  name: string;
}

export default function DocDiagram({name}: DocDiagramProps): ReactNode {
  const {i18n} = useDocusaurusContext();
  const isZh = i18n.currentLocale === 'zh-Hans';
  const Component = DIAGRAM_REGISTRY[name];

  if (!Component) {
    throw new Error(`[DocDiagram] Unknown diagram name: "${name}"`);
  }

  return <Component isZh={isZh} />;
}
