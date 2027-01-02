import React, {type ReactNode} from 'react';
import {
  useVersions,
  useActiveDocContext,
  useDocsVersionCandidates,
  useDocsPreferredVersion,
  type GlobalVersion,
  type GlobalDoc,
  type ActiveDocContext,
} from '@docusaurus/plugin-content-docs/client';
import {translate} from '@docusaurus/Translate';
import {useHistorySelector} from '@docusaurus/theme-common';
import DefaultNavbarItem from '@theme/NavbarItem/DefaultNavbarItem';
import DropdownNavbarItem from '@theme/NavbarItem/DropdownNavbarItem';
import type {Props as DocsVersionDropdownProps} from '@theme/NavbarItem/DocsVersionDropdownNavbarItem';
import type {LinkLikeNavbarItemProps} from '@theme/NavbarItem';

interface VersionItem {
  version: GlobalVersion;
  label: string;
}

type ExtendedProps = DocsVersionDropdownProps & {
  label?: string;
};

function getVersionItems(
  versions: GlobalVersion[],
  configs?: ExtendedProps['versions'],
): VersionItem[] {
  if (configs) {
    const versionMap = new Map(versions.map((version) => [version.name, version]));
    const toVersionItem = (name: string, config?: {label?: string}): VersionItem => {
      const version = versionMap.get(name);
      if (!version) {
        throw new Error(
          `No docs version exist for name '${name}', please verify your 'docsVersionDropdown' navbar item versions config.\nAvailable version names:\n- ${versions
            .map((v) => v.name)
            .join('\n- ')}`,
        );
      }
      return {version, label: config?.label ?? version.label};
    };
    if (Array.isArray(configs)) {
      return configs.map((name) => toVersionItem(name));
    }
    return Object.entries(configs).map(([name, config]) => toVersionItem(name, config));
  }
  return versions.map((version) => ({version, label: version.label}));
}

function getVersionMainDoc(version: GlobalVersion): GlobalDoc {
  return version.docs.find((doc) => doc.id === version.mainDocId) ?? version.docs[0];
}

function getVersionTargetDoc(
  version: GlobalVersion,
  activeDocContext: ActiveDocContext,
): GlobalDoc {
  return activeDocContext.alternateDocVersions[version.name] ?? getVersionMainDoc(version);
}

export default function DocsVersionDropdownNavbarItem({
  mobile,
  docsPluginId,
  dropdownActiveClassDisabled,
  dropdownItemsBefore,
  dropdownItemsAfter,
  versions: configs,
  label,
  ...props
}: ExtendedProps): ReactNode {
  const search = useHistorySelector((history) => history.location.search);
  const hash = useHistorySelector((history) => history.location.hash);
  const activeDocContext = useActiveDocContext(docsPluginId);
  const {savePreferredVersionName} = useDocsPreferredVersion(docsPluginId);
  const versions = useVersions(docsPluginId);
  const versionItems = getVersionItems(versions, configs);

  const candidates = useDocsVersionCandidates(docsPluginId);
  const candidateItems = candidates
    .map((candidate) => versionItems.find((vi) => vi.version === candidate))
    .filter((vi): vi is VersionItem => vi !== undefined);
  const displayedVersionItem = candidateItems[0] ?? versionItems[0];

  function versionItemToLink({version, label: itemLabel}: VersionItem): LinkLikeNavbarItemProps {
    const targetDoc = getVersionTargetDoc(version, activeDocContext);
    return {
      label: itemLabel,
      to: `${targetDoc.path}${search}${hash}`,
      isActive: () =>
        version === (activeDocContext.activeVersion ?? displayedVersionItem.version),
      onClick: () => savePreferredVersionName(version.name),
    };
  }

  const items: LinkLikeNavbarItemProps[] = [
    ...(dropdownItemsBefore ?? []),
    ...versionItems.map(versionItemToLink),
    ...(dropdownItemsAfter ?? []),
  ];

  const triggerLabel =
    label ??
    (mobile && items.length > 1
      ? translate({
          id: 'theme.navbar.mobileVersionsDropdown.label',
          message: 'Versions',
          description: 'The label for the navbar versions dropdown on mobile view',
        })
      : displayedVersionItem.label);

  const dropdownTo =
    mobile && items.length > 1
      ? undefined
      : getVersionTargetDoc(displayedVersionItem.version, activeDocContext).path;

  const isTriggerActive = dropdownActiveClassDisabled
    ? () => false
    : () => Boolean(activeDocContext.activeVersion);

  if (items.length <= 1) {
    return (
      <DefaultNavbarItem
        {...props}
        mobile={mobile}
        label={triggerLabel}
        to={dropdownTo}
        isActive={isTriggerActive}
      />
    );
  }

  return (
    <DropdownNavbarItem
      {...props}
      mobile={mobile}
      label={triggerLabel}
      to={dropdownTo}
      items={items}
      isActive={isTriggerActive}
    />
  );
}
