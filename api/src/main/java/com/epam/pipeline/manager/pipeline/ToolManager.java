/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.manager.pipeline;

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.dao.tool.ToolDao;
import com.epam.pipeline.dao.tool.ToolVulnerabilityDao;
import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.contextual.ContextualPreferenceExternalResource;
import com.epam.pipeline.entity.contextual.ContextualPreferenceLevel;
import com.epam.pipeline.entity.docker.ImageDescription;
import com.epam.pipeline.entity.docker.ImageHistoryLayer;
import com.epam.pipeline.entity.docker.ManifestV2;
import com.epam.pipeline.entity.docker.ToolDescription;
import com.epam.pipeline.entity.docker.ToolImageDockerfile;
import com.epam.pipeline.entity.docker.ToolVersion;
import com.epam.pipeline.entity.docker.ToolVersionAttributes;
import com.epam.pipeline.entity.docker.ToolVersionDeletionMode;
import com.epam.pipeline.entity.execution.OSSpecificLaunchCommandTemplate;
import com.epam.pipeline.entity.pipeline.DockerRegistry;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.ToolGroup;
import com.epam.pipeline.entity.pipeline.ToolScanStatus;
import com.epam.pipeline.entity.pipeline.ToolWithIssuesCount;
import com.epam.pipeline.entity.scan.ToolDependency;
import com.epam.pipeline.entity.scan.ToolOSVersion;
import com.epam.pipeline.entity.scan.ToolOSVersionExecutionPermit;
import com.epam.pipeline.entity.scan.ToolScanResult;
import com.epam.pipeline.entity.scan.ToolVersionScanResult;
import com.epam.pipeline.entity.scan.ToolVersionScanResultView;
import com.epam.pipeline.entity.scan.Vulnerability;
import com.epam.pipeline.entity.scan.VulnerabilitySeverity;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.tool.ToolSymlinkRequest;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.exception.docker.DockerConnectionException;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.docker.DockerClient;
import com.epam.pipeline.manager.docker.DockerParsingUtils;
import com.epam.pipeline.manager.docker.DockerRegistryManager;
import com.epam.pipeline.manager.docker.ToolVersionManager;
import com.epam.pipeline.manager.docker.scan.ToolScanManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.SecuredEntityManager;
import com.epam.pipeline.manager.security.acl.AclSync;
import com.epam.pipeline.utils.StreamUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.epam.pipeline.manager.docker.DockerParsingUtils.processCommands;
import static com.epam.pipeline.manager.pipeline.ToolUtils.PATH_DELIMITER;
import static com.epam.pipeline.manager.pipeline.ToolUtils.REPOSITORY_AND_IMAGE;
import static com.epam.pipeline.manager.pipeline.ToolUtils.TAG_DELIMITER;
import static com.epam.pipeline.manager.pipeline.ToolUtils.getImageWithoutTag;

@Slf4j
@Service
@AclSync
public class ToolManager implements SecuredEntityManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(ToolManager.class);

    // a digest as the OCI image specification defines it, e.g. sha256:6c3c62...
    private static final Pattern DIGEST_PATTERN =
            Pattern.compile("^[a-z0-9]+(?:[+._-][a-z0-9]+)*:[a-zA-Z0-9=_-]+$");
    private static final String LATEST_TAG = "latest";
    private static final int KB_SIZE = 1000;
    private static final long SECONDS_IN_HOUR = 3600;
    private static final String CMD_DOCKER_COMMAND = "CMD";
    private static final String ENTRYPOINT_DOCKER_COMMAND = "ENTRYPOINT";
    private static final String SHELL_FORM_PREFIX = "\"/bin/sh\" \"-c\"";

    @Autowired
    private ToolDao toolDao;

    @Autowired
    private ToolVulnerabilityDao toolVulnerabilityDao;

    @Autowired
    private MessageHelper messageHelper;

    @Autowired
    private DockerRegistryManager dockerRegistryManager;

    @Autowired
    private AuthManager authManager;

    @Autowired
    private ToolGroupManager toolGroupManager;

    @Autowired
    private ToolScanManager toolScanManager;

    @Autowired
    private PreferenceManager preferenceManager;

    @Autowired
    private InstanceOfferManager instanceOfferManager;

    @Autowired
    private ToolVersionManager toolVersionManager;

    /**
     * Creates a new Tool in the requested group
     * @param tool a tool to create
     * @return newly created group
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool create(final Tool tool, final boolean checkExistence) {
        Assert.notNull(tool.getImage(), messageHelper.getMessage(MessageConstants.ERROR_PARAMETER_REQUIRED,
                "image", Tool.class.getSimpleName()));
        Assert.notNull(tool.getCpu(), messageHelper.getMessage(MessageConstants.ERROR_PARAMETER_REQUIRED,
                "cpu", Tool.class.getSimpleName()));
        Assert.notNull(tool.getRam(), messageHelper.getMessage(MessageConstants.ERROR_PARAMETER_REQUIRED,
                "ram", Tool.class.getSimpleName()));
        Assert.notNull(tool.getToolGroupId(), messageHelper.getMessage(MessageConstants.ERROR_PARAMETER_REQUIRED,
                 "toolGroupId", Tool.class.getSimpleName()));

        ToolGroup group = toolGroupManager.load(tool.getToolGroupId());
        tool.setParent(group);
        tool.setRegistryId(group.getRegistryId());
        tool.setToolGroupId(group.getId());
        if (!StringUtils.hasText(tool.getOwner())) {
            tool.setOwner(authManager.getAuthorizedUser());
        }
        tool.setLink(null);

        Assert.isTrue(isToolUniqueInGroup(tool.getImage(), group.getId()),
                      messageHelper.getMessage(MessageConstants.ERROR_TOOL_ALREADY_EXIST, tool.getImage(),
                                               group.getName()));
        validateInstanceType(null, tool.getInstanceType());
        DockerRegistry registry = dockerRegistryManager.load(group.getRegistryId());
        if (checkExistence) {
            try {
                List<String> tags = dockerRegistryManager.loadImageTags(registry, tool.getImage());
                Assert.isTrue(!CollectionUtils.isEmpty(tags),
                        messageHelper.getMessage(MessageConstants.ERROR_TOOL_IMAGE_UNAVAILABLE, tool.getImage()));
            } catch (DockerConnectionException e) {
                throw new IllegalArgumentException(
                        messageHelper.getMessage(MessageConstants.ERROR_TOOL_IMAGE_UNAVAILABLE, tool.getImage()));
            }
        }

        toolDao.createTool(tool);
        try {
            List<String> tags = dockerRegistryManager.loadImageTags(registry, tool.getImage());
            for (String tag : tags) {
                final DockerClient dockerClient = dockerRegistryManager.getDockerClient(registry, tool.getImage());
                final String digest = dockerClient.getVersionAttributes(registry, tool.getImage(), tag).getDigest();
                toolVersionManager.updateOrCreateToolVersion(
                        tool.getId(), tag, tool.getImage(), registry, dockerClient
                );
                updateToolVersionScanStatus(tool.getId(), ToolScanStatus.NOT_SCANNED,
                        DateUtils.now(), tag, null, digest, new HashMap<>(), null, null);
            }
        } catch (DockerConnectionException e) {
            throw new IllegalArgumentException(
                    messageHelper.getMessage(MessageConstants.ERROR_TOOL_IMAGE_UNAVAILABLE, tool.getImage()));
        }
        return tool;
    }


    @Transactional(propagation = Propagation.REQUIRED)
    public Tool updateTool(Tool tool) {
        Tool loadedTool = toolDao.loadTool(tool.getRegistryId(), tool.getImage());
        validateToolNotNull(loadedTool, tool.getImage());
        validateToolCanBeModified(loadedTool);

        if (!StringUtils.isEmpty(tool.getCpu())) {
            loadedTool.setCpu(tool.getCpu());
        }
        if (!StringUtils.isEmpty(tool.getRam())) {
            loadedTool.setRam(tool.getRam());
        }
        validateInstanceType(loadedTool.getId(), tool.getInstanceType());

        loadedTool.setInstanceType(tool.getInstanceType());
        loadedTool.setDisk(tool.getDisk());
        loadedTool.setDescription(tool.getDescription());
        loadedTool.setShortDescription(tool.getShortDescription());
        loadedTool.setLabels(tool.getLabels());
        loadedTool.setEndpoints(tool.getEndpoints());
        loadedTool.setDefaultCommand(tool.getDefaultCommand());
        loadedTool.setAllowSensitive(tool.isAllowSensitive());
        loadedTool.setAllowCommit(tool.isAllowCommit());

        toolDao.updateTool(loadedTool);
        return loadedTool;
    }

    /**
     * Sets a tool's default version: it is used in place of the "latest" one, f.i. it is launched,
     * if a tool's image is specified without a tag
     * @param id tool's id
     * @param version an existing tool's version
     * @return the updated tool
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool updateToolDefaultVersion(final Long id, final String version) {
        final Tool tool = loadExisting(id);
        validateToolCanBeModified(tool);
        Assert.isTrue(StringUtils.hasText(version), messageHelper.getMessage(
                MessageConstants.ERROR_PARAMETER_REQUIRED, "version", Tool.class.getSimpleName()));
        Assert.isTrue(loadTags(tool).contains(version), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_DEFAULT_VERSION_NOT_FOUND, version, tool.getImage()));
        toolDao.updateDefaultVersion(tool.getId(), version);
        tool.setDefaultVersion(version);
        return tool;
    }

    /**
     * Removes a tool's default version, so that the "latest" one is used again
     * @param id tool's id
     * @return the updated tool
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool deleteToolDefaultVersion(final Long id) {
        final Tool tool = loadExisting(id);
        validateToolCanBeModified(tool);
        toolDao.updateDefaultVersion(tool.getId(), null);
        tool.setDefaultVersion(null);
        return tool;
    }


    /**
     * Loads all tools for the specified registry and labels.
     * @param registry registry name where tool is located, optional,
     *                 if it doesn't exist tools for all registries will be loaded.
     * @param labels labels of a tool, optional, if it doesn't exist filtering by labels will not be applied.
     * @return list of all matched tools
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public List<Tool> loadAllTools(String registry, List<String> labels) {
        Long registryId = !StringUtils.isEmpty(registry)
                ? dockerRegistryManager.loadByNameOrId(registry).getId()
                : null;
        return toolDao.loadAllTools(registryId, labels);
    }

    @Override
    public Tool load(Long id) {
        return toolDao.loadTool(id);
    }

    public Tool loadExisting(final Long id) {
        final Tool tool = toolDao.loadTool(id);
        validateToolNotNull(tool, id);
        return tool;
    }

    @Override
    public AbstractSecuredEntity changeOwner(Long id, String owner) {
        Tool tool = toolDao.loadTool(id);
        tool.setOwner(owner);
        toolDao.updateOwner(tool);
        return tool;
    }

    @Override public AclClass getSupportedClass() {
        return AclClass.TOOL;
    }

    /**
     * Loads all tools from a database.
     * @return list of all tools in database
     */
    public List<Tool> loadAllTools() {
        return loadAllTools(null, null);
    }

    public List<Tool> loadToolsByGroup(Long groupId) {
        return toolDao.loadToolsByGroup(groupId);
    }

    public List<ToolWithIssuesCount> loadToolsWithIssuesCountByGroup(Long groupId) {
        return toolDao.loadToolsWithIssuesCountByGroup(groupId);
    }

    /**
     * Tries to parse repository and image name from a string of pattern 'repo:5000/image'
     * @param identifier
     * @return
     */
    @Override
    public Tool loadByNameOrId(String identifier) {
        if (NumberUtils.isDigits(identifier)) {
            Tool imageTool = toolDao.loadTool(Long.parseLong(identifier));
            if (imageTool != null) {
                return imageTool;
            }
        }

        Matcher matcher = REPOSITORY_AND_IMAGE.matcher(identifier);
        String repository = "";
        String imageName;
        String imageWithTag;

        if (matcher.find()) {
            repository = matcher.group(1);
            imageWithTag = matcher.group(2);
            imageName = getImageWithoutTag(imageWithTag);
        } else {
            imageWithTag = identifier;
            imageName = getImageWithoutTag(identifier);
        }

        if (!imageAndTagAreValid(imageWithTag)) {
            throw new IllegalArgumentException(
                    messageHelper.getMessage(MessageConstants.ERROR_INVALID_IMAGE_REPOSITORY, repository)
            );
        }

        Tool imageTool = fetchTool(repository, imageName);

        if ((!repository.isEmpty() && !repository.equals(imageTool.getRegistry()))) {
            throw new IllegalArgumentException(
                    messageHelper.getMessage(MessageConstants.ERROR_INVALID_IMAGE_REPOSITORY, repository)
            );
        }

        //return value with tag
        imageTool.setImage(imageWithTag);
        return imageTool;
    }

    public String getExternalToolName(String toolName) {
        Matcher matcher = REPOSITORY_AND_IMAGE.matcher(toolName);
        Assert.state(matcher.find(),
                messageHelper.getMessage(MessageConstants.ERROR_TOOL_INVALID_IMAGE, toolName));
        String registryPath = matcher.group(1);
        DockerRegistry dockerRegistry = dockerRegistryManager.loadByNameOrId(registryPath);
        Assert.state(StringUtils.hasText(dockerRegistry.getExternalUrl()),
                messageHelper.getMessage(MessageConstants.ERROR_DOCKER_REGISTRY_NO_EXTERNAL,
                        dockerRegistry.getPath()));
        return toolName.replace(registryPath, dockerRegistry.getExternalUrl());
    }

    /**
     * Resolves tool symlinks if there are any by the given image name.
     *
     * @param image Image name.
     * @return Resolved tool.
     */
    public Tool resolveSymlinks(final String image) {
        final Tool tool = loadToolWithFullImageName(image);
        return tool.isNotSymlink() ? tool : loadToolWithFullImageName(tool.getLink(), image);
    }

    private Tool loadToolWithFullImageName(final String image) {
        final Tool tool = loadByNameOrId(image);
        validateToolNotNull(tool, image);
        tool.setImage(getFullImageNameWithSameTag(tool, image));
        return tool;
    }

    private Tool loadToolWithFullImageName(final Long id, final String image) {
        final Tool tool = load(id);
        validateToolNotNull(tool, id);
        tool.setImage(getFullImageNameWithSameTag(tool, image));
        return tool;
    }

    private String getFullImageNameWithSameTag(final Tool tool, final String image) {
        return tool.getRegistry()
                + PATH_DELIMITER
                + getImageWithoutTag(tool.getImage())
                + TAG_DELIMITER
                + getTagFromImageName(image, resolveDefaultVersion(tool));
    }

    @Override
    public Integer loadTotalCount() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Collection<Tool> loadAllWithParents(Integer page, Integer pageSize) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Tool loadWithParents(final Long id) {
        return load(id);
    }

    /**
     * Load a Tool from the database
     * @param registry registry identifier
     * @param image Tool's image
     * @return the loaded Tool entity
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public Tool loadTool(String registry, final String image) {
        if (StringUtils.isEmpty(registry)) {
            return loadByNameOrId(image);
        } else {
            return fetchTool(registry, image);
        }
    }

    /**
     * Checks whether commit operation is allowed for the given tool
     *
     * @param registry registry identifier
     * @param image    Tool's image
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public void validateCommitOperationAllowed(final String registry, final String image) {
        final Tool tool = loadTool(registry, image);
        Assert.isTrue(tool.isAllowCommit(),
                      messageHelper.getMessage(MessageConstants.ERROR_COMMIT_OPERATION_IS_FORBIDDEN, image));
        Assert.isTrue(findToolVersion(tool).map(ToolVersion::isAllowCommit).orElse(true),
                      messageHelper.getMessage(MessageConstants.ERROR_COMMIT_OPERATION_IS_FORBIDDEN, image));
    }

    public void validateCommitOperationAllowed(final String image) {
        validateCommitOperationAllowed(null, image);
    }

    /**
     * Deletes a Tool from the database and from Docker Registry
     * @param registry registry identifier
     * @param image Tool's image
     * @param hard flag determines if the real image from Docker Registry should be deleted
     * @return the deleted Tool entity
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool delete(String registry, final String image, boolean hard) {
        Tool tool = loadTool(registry, image);
        deleteTool(tool, image, hard);
        return tool;
    }

    /**
     * Deletes a tools
     * @param tool to delete
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool delete(final Tool tool) {
        deleteTool(tool, tool.getImage(), false);
        return tool;
    }

    private void deleteTool(final Tool tool, final String image, final boolean hard) {
        if (tool.isNotSymlink()) {
            if (hard) {
                DockerRegistry dockerRegistry = dockerRegistryManager.load(tool.getRegistryId());
                List<String> tags = dockerRegistryManager.loadImageTags(dockerRegistry, image);

                for (String tag : tags) {
                    Optional<ManifestV2> manifestOpt =
                            dockerRegistryManager.deleteImage(dockerRegistry, tool.getImage(), tag);
                    manifestOpt.filter(this::hasBlobs).ifPresent(manifest -> {
                        dockerRegistryManager.deleteLayer(dockerRegistry, image, manifest.getConfig().getDigest());

                        Collections.reverse(manifest.getLayers());
                        for (ManifestV2.Config layer : manifest.getLayers()) {
                            dockerRegistryManager.deleteLayer(dockerRegistry, image, layer.getDigest());
                        }
                    });
                }
            }
            toolVulnerabilityDao.loadAllToolVersionScans(tool.getId()).values()
                    .forEach(versionScan -> deleteToolVersionScan(tool.getId(), versionScan.getVersion()));
            toolDao.deleteToolIcon(tool.getId());
            toolVersionManager.deleteToolVersions(tool.getId());
        }
        toolDao.deleteTool(tool.getId());
    }

    /**
     * A manifest list (a multi platform image) references no blobs itself: blobs of the image manifests
     * it refers to are removed by a registry garbage collection.
     */
    private boolean hasBlobs(final ManifestV2 manifest) {
        return Objects.nonNull(manifest.getConfig()) && Objects.nonNull(manifest.getLayers());
    }

    private void deleteToolVersionScan(Long toolId, String version) {
        toolVulnerabilityDao.deleteToolVersionScan(toolId, version);
        toolVulnerabilityDao.deleteVulnerabilities(toolId, version);
        toolVulnerabilityDao.deleteDependencies(toolId, version);
    }

    /**
     * Deletes Tool's version (a tag) from Docker Registry by the digest of its manifest,
     * see {@link #deleteToolVersion(String, String, String, ToolVersionDeletionMode)}.
     *
     * @param registry registry identifier
     * @param image Tool's image
     * @param version tag from registry
     * @return Tool entity, which version was deleted
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool deleteToolVersion(final String registry, final String image, final String version) {
        return deleteToolVersion(registry, image, version, ToolVersionDeletionMode.DIGEST);
    }

    /**
     * Deletes Tool's version (a tag) from Docker Registry.
     *
     * In {@link ToolVersionDeletionMode#DIGEST} mode the manifest, the tag points to, is deleted. A registry
     * removes every other tag, that points to the same manifest, as well, therefore such tags are deleted
     * from the database together with the selected one.
     *
     * In {@link ToolVersionDeletionMode#TAG} mode only the selected tag is removed, while the manifest
     * and the other tags, that point to it, are kept.
     *
     * The default version of the tool is reset, if it is among the deleted tags.
     *
     * @param registry registry identifier
     * @param image Tool's image
     * @param version tag from registry
     * @param mode defines what is removed from a registry
     * @return Tool entity, which version was deleted
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool deleteToolVersion(final String registry, final String image, final String version,
                                  final ToolVersionDeletionMode mode) {
        final Tool tool = loadTool(registry, image);
        validateToolNotNull(tool, image);
        validateToolCanBeModified(tool);
        final boolean tagOnly = mode == ToolVersionDeletionMode.TAG;
        // the digests are compared before the deletion removes them from the database
        final boolean sharesDefaultVersionManifest = !tagOnly && isDefaultVersionDeletedWith(tool, version);
        // a default version, that shares the manifest by the recorded digests, is deleted along with it,
        // even if a registry fails to report it as a sharing tag
        final List<String> deletedVersions = tagOnly
                ? deleteToolTagFromRegistry(tool, version)
                : deleteToolVersionFromRegistry(tool, version, sharesDefaultVersionManifest
                        ? tool.getDefaultVersion() : null);
        deletedVersions.forEach(deletedVersion -> {
            deleteToolVersionScan(tool.getId(), deletedVersion);
            toolVersionManager.deleteToolVersion(tool.getId(), deletedVersion);
        });
        if (sharesDefaultVersionManifest || deletedVersions.contains(tool.getDefaultVersion())) {
            toolDao.updateDefaultVersion(tool.getId(), null);
            tool.setDefaultVersion(null);
        }
        return tool;
    }

    /**
     * A registry deletes a version by its manifest, so the default version is deleted along with any version,
     * which refers to the same manifest
     */
    private boolean isDefaultVersionDeletedWith(final Tool tool, final String version) {
        final String defaultVersion = tool.getDefaultVersion();
        if (!StringUtils.hasText(defaultVersion)) {
            return false;
        }
        if (defaultVersion.equals(version)) {
            return true;
        }
        final Optional<String> digest = findVersionDigest(tool, version);
        return digest.isPresent() && digest.equals(findVersionDigest(tool, defaultVersion));
    }

    private Optional<String> findVersionDigest(final Tool tool, final String version) {
        return toolVersionManager.findToolVersion(tool.getId(), version)
                .map(ToolVersion::getDigest)
                .filter(StringUtils::hasText);
    }

    /**
     * Removes a tool version (a tag) from a docker registry by deleting the manifest it points to.
     *
     * It shall be done before the corresponding version data is removed from the database: if a version cannot
     * be deleted from a registry, the whole operation is rolled back. Otherwise a version, that is still listed
     * by a registry, remains shown in the UI, but without any details (an OS, a digest, a size, etc.),
     * cannot be scanned and cannot be deleted anymore, since there is no data to delete in the database
     * and a preceding deletion attempt has already made its manifest unresolvable.
     *
     * The outcome is derived from the registry responses rather than from a repeated tag listing: a listing
     * is the only way to detect a tag, that a registry has not removed along with its manifest, but it may lag
     * behind the deletion, and a lagging listing must not turn a successful deletion into a failure.
     *
     * @param knownSharingTag a tag, that is known to share the manifest, even if a registry does not report it
     * @return the deleted tag followed by the other tags, that a registry removes together with the manifest
     */
    private List<String> deleteToolVersionFromRegistry(final Tool tool, final String version,
                                                       final String knownSharingTag) {
        final DockerRegistry dockerRegistry = dockerRegistryManager.load(tool.getRegistryId());
        final String image = tool.getImage();
        final List<String> sharingTags = dockerRegistryManager.findTagsSharingManifest(
                dockerRegistry, image, version);
        if (!sharingTags.isEmpty()) {
            LOGGER.info("Version {} of tool {} shares its manifest with versions {}, they will be deleted as well",
                    version, image, sharingTags);
        }
        dockerRegistryManager.deleteImage(dockerRegistry, image, version);
        final List<String> deletedVersions = new ArrayList<>();
        deletedVersions.add(version);
        deletedVersions.addAll(sharingTags);
        if (StringUtils.hasText(knownSharingTag) && !deletedVersions.contains(knownSharingTag)) {
            deletedVersions.add(knownSharingTag);
        }
        final List<String> listedTags = dockerRegistryManager.findImageTags(dockerRegistry, image);
        deletedVersions.stream()
                .filter(listedTags::contains)
                .forEach(danglingVersion -> removeDanglingTag(dockerRegistry, image, danglingVersion));
        return deletedVersions;
    }

    private void removeDanglingTag(final DockerRegistry dockerRegistry, final String image, final String version) {
        LOGGER.warn("Version {} of tool {} is still listed by registry {} after the deletion of its manifest, "
                + "trying to remove a dangling tag", version, image, dockerRegistry.getPath());
        removeTag(dockerRegistry, image, version);
    }

    /**
     * Removes only a tool version (a tag) from a docker registry, the manifest it points to is kept.
     *
     * The tag is repointed to the same empty manifest list as any other removed tag, and that list is deleted,
     * see {@link DockerRegistryManager#untagImage(DockerRegistry, String, String)}. So two tags of the same image,
     * removed at the same time, may be removed by one deletion: the other one then fails, and its version is kept
     * in the database, while the registry no longer lists it.
     *
     * @return the removed tag
     */
    private List<String> deleteToolTagFromRegistry(final Tool tool, final String version) {
        final DockerRegistry dockerRegistry = dockerRegistryManager.load(tool.getRegistryId());
        removeTag(dockerRegistry, tool.getImage(), version);
        return Collections.singletonList(version);
    }

    private void removeTag(final DockerRegistry dockerRegistry, final String image, final String version) {
        Assert.isTrue(dockerRegistryManager.untagImage(dockerRegistry, image, version),
                messageHelper.getMessage(MessageConstants.ERROR_TOOL_VERSION_DELETE_FAILED, version, image));
    }

    public List<String> loadTags(Long id) {
        Tool tool = load(id);
        validateToolNotNull(tool, id);
        return tool.isSymlink() ? loadTags(tool.getLink()) : loadTags(tool);
    }

    public List<String> loadTags(final Tool tool) {
        return dockerRegistryManager.loadImageTags(dockerRegistryManager.load(tool.getRegistryId()), tool);
    }

    public ImageDescription loadToolDescription(Long id, String tag) {
        Tool tool = load(id);
        validateToolNotNull(tool, id);
        return tool.isSymlink() ? loadToolDescription(tool.getLink(), tag) : loadToolDescription(tool, tag);
    }

    private ImageDescription loadToolDescription(final Tool tool, final String tag) {
        return dockerRegistryManager.getImageDescription(
                dockerRegistryManager.load(tool.getRegistryId()), tool.getImage(), tag);
    }

    public List<ImageHistoryLayer> loadToolHistory(final Long id, final String tag) {
        final Tool tool = load(id);
        validateToolNotNull(tool, id);
        return tool.isSymlink() ? loadToolHistory(tool.getLink(), tag) : loadToolHistory(tool, tag);
    }

    public ToolImageDockerfile loadDockerFile(final Long id, final String tag, final String from) {
        final List<String> commands = loadToolHistory(id, tag).stream()
                .map(ImageHistoryLayer::getCommand)
                .collect(Collectors.toList());

        final List<String> commandsPatternsToFilter = StreamUtils.appended(
                preferenceManager.getPreference(SystemPreferences.LAUNCH_POD_CMD_TEMPLATE_LINUX)
                        .stream().map(OSSpecificLaunchCommandTemplate::command),
                preferenceManager.getPreference(SystemPreferences.LAUNCH_POD_CMD_TEMPLATE_WINDOWS)
        ).map(DockerParsingUtils::getLaunchPodPattern).collect(Collectors.toList());

        return ToolImageDockerfile.builder()
                .toolId(id)
                .toolVersion(tag)
                .content(processCommands(from, commands, commandsPatternsToFilter))
                .build();
    }

    public String loadToolDefaultCommand(final Long id, final String tag) {
        return toolVulnerabilityDao.loadToolVersionScan(id, tag)
                .map(ToolVersionScanResult::getDefaultCmd)
                .orElseGet(() -> loadToolDefaultCommand(loadToolHistory(id, tag)));
    }

    public String loadToolDefaultCommand(final List<ImageHistoryLayer> imageHistory) {
        final List<String> commands = imageHistory
            .stream()
            .map(ImageHistoryLayer::getCommand)
            .collect(Collectors.toList());
        final Pair<Integer, Integer> defaultsPositions = getDefaultsPositions(commands);
        final int entrypointPos = defaultsPositions.getLeft();
        final int cmdPos = defaultsPositions.getRight();

        if (entrypointPos > -1) {
            final String entrypointInstruction =
                getTrimmedInstruction(commands.get(entrypointPos));
            if (cmdPos > entrypointPos) {
                final String cmdInstruction =
                    getTrimmedInstruction(commands.get(cmdPos));
                if (!(entrypointInstruction.startsWith(SHELL_FORM_PREFIX)
                      && cmdInstruction.startsWith(SHELL_FORM_PREFIX))) {
                    return String.join(" ", entrypointInstruction, cmdInstruction);
                }
            }
            return entrypointInstruction;
        } else if (cmdPos > -1) {
            return getTrimmedInstruction(commands.get(cmdPos));
        }
        return "";
    }

    private String getTrimmedInstruction(final String command) {
        return command.substring(command.indexOf('[') + 1, command.lastIndexOf(']')).trim();
    }

    /**
     * Searches for ENTRYPOINT and CMD instructions in tool's image history.
     *
     * @param commands list, containing image's commands history
     * @return 2 long values, describing last positions of ENTRYPOINT and CMD instruction (-1 if none found)
     */
    private Pair<Integer, Integer> getDefaultsPositions(final List<String> commands) {
        int entrypointPos = -1;
        int cmdPos = -1;
        for (int i = 0; i < commands.size(); i++) {
            final String command = commands.get(i);
            if (command.toUpperCase().trim().startsWith(ENTRYPOINT_DOCKER_COMMAND)) {
                entrypointPos = i;
            } else if (command.toUpperCase().trim().startsWith(CMD_DOCKER_COMMAND)) {
                cmdPos = i;
            }
        }
        return Pair.of(entrypointPos, cmdPos);
    }

    private List<ImageHistoryLayer> loadToolHistory(final Tool tool, final String tag) {
        return dockerRegistryManager.getImageHistory(
                dockerRegistryManager.load(tool.getRegistryId()), tool.getImage(), tag);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void updateToolVulnerabilities(List<Vulnerability> vulnerabilities, long toolId, String version) {
        LOGGER.debug("Update tool with id: " + toolId + " and version "
                + version + " with " + vulnerabilities.size() + " vulnerabilities");
        final Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        validateToolCanBeModified(tool);
        vulnerabilities.forEach(v -> v.setCreatedDate(new Date()));
        toolVulnerabilityDao.deleteVulnerabilities(toolId, version);
        toolVulnerabilityDao.createVulnerabilityRecords(vulnerabilities, toolId, version);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void updateToolDependencies(List<ToolDependency> dependencies, long toolId, String version) {
        LOGGER.debug("Update tool with id: " + toolId + " and version "
                + version + " with " + dependencies.size() + " dependencies");
        final Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        validateToolCanBeModified(tool);
        toolVulnerabilityDao.deleteDependencies(toolId, version);
        toolVulnerabilityDao.createDependencyRecords(dependencies, toolId, version);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void updateToolVersionScanStatus(long toolId, ToolScanStatus newStatus, Date scanDate,
                                            String version, ToolOSVersion toolOSVersion,
                                            String layerRef, String digest,
                                            Map<VulnerabilitySeverity, Integer> vulnerabilityCount,
                                            String defaultCmd, Integer layersCount, boolean cudaAvailable) {
        final Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        validateToolCanBeModified(tool);
        Optional<ToolVersionScanResult> prev = loadToolVersionScan(tool, version);
        if (prev.isPresent()) {
            ToolVersionScanResult scanResult = prev.get();
            boolean whiteList = scanResult.isFromWhiteList();
            if (scanResult.getDigest() == null || !scanResult.getDigest().equals(digest)) {
                log.debug("Digests are not match! If version was from white list, it will be deleted!");
                whiteList = false;
            }
            toolVulnerabilityDao.updateToolVersionScan(toolId, version, toolOSVersion, layerRef, digest, newStatus,
                    scanDate, whiteList, vulnerabilityCount, defaultCmd, layersCount, cudaAvailable);
        } else {
            toolVulnerabilityDao.insertToolVersionScan(toolId, version, toolOSVersion, layerRef,
                    digest, newStatus, scanDate, vulnerabilityCount, defaultCmd, layersCount, cudaAvailable);
        }
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void updateToolVersionScanStatus(long toolId, ToolScanStatus newStatus, Date scanDate,
                                            String version, String layerRef, String digest,
                                            Map<VulnerabilitySeverity, Integer> vulnerabilityCount,
                                            String defaultCmd, Integer layersCount) {
        updateToolVersionScanStatus(toolId, newStatus, scanDate, version, null, layerRef, digest,
                vulnerabilityCount, defaultCmd, layersCount, false);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public ToolVersionScanResult updateWhiteListWithToolVersionStatus(long toolId, String version,
                                                                      boolean fromWhiteList) {
        final Tool tool = load(toolId);
        final Optional<ToolVersionScanResult> toolVersionScanResult =
                prepareToolVersionScanForUpdate(tool, toolId, version);

        // if tool version shall be added to white list, disable black list if present
        final boolean fromBlackList = !fromWhiteList
                && toolVersionScanResult.map(ToolVersionScanResult::isFromBlackList).orElse(false);

        toolVulnerabilityDao.updateWhiteAndBlackListWithToolVersion(toolId, version, fromWhiteList,
                fromBlackList);
        return loadToolVersionScan(tool, version).orElse(null);
    }
    
    @Transactional(propagation = Propagation.REQUIRED)
    public ToolVersionScanResult updateBlackListWithToolVersionStatus(final long toolId, final String version,
                                                                      final boolean fromBlackList) {
        final Tool tool = load(toolId);
        final Optional<ToolVersionScanResult> toolVersionScanResult =
                prepareToolVersionScanForUpdate(tool, toolId, version);

        // if tool version shall be added to black list, disable white list if present
        final boolean fromWhiteList = !fromBlackList
                && toolVersionScanResult.map(ToolVersionScanResult::isFromWhiteList).orElse(false);

        toolVulnerabilityDao.updateWhiteAndBlackListWithToolVersion(toolId, version, fromWhiteList,
                fromBlackList);
        return loadToolVersionScan(tool, version).orElse(null);
    }

    public Optional<ToolVersionScanResult> loadToolVersionScan(long toolId, String version) {
        final Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        return tool.isSymlink() ? loadToolVersionScan(tool.getLink(), version) : loadToolVersionScan(tool, version);
    }

    private Optional<ToolVersionScanResult> loadToolVersionScan(final Tool tool, final String version) {
        final Optional<ToolVersionScanResult> result = toolVulnerabilityDao.loadToolVersionScan(tool.getId(), version);
        result.ifPresent(scanResult -> {
            if (scanResult.getScanDate() != null) {
                int graceHours = preferenceManager.getPreference(SystemPreferences.DOCKER_SECURITY_TOOL_GRACE_HOURS);
                scanResult.setGracePeriod(
                        Date.from(scanResult.getScanDate().toInstant().plusSeconds(graceHours * SECONDS_IN_HOUR)));
            }
        });
        return result;
    }

    /**
     * Loads persisted tool scan status and tool's vulnerabilities
     * @param registry a registry path, where tool is located
     * @param id Tool's id or image
     * @return a {@link ToolScanResult}, containing tool's scan status and vulnerabilities
     */
    public ToolScanResult loadToolScanResult(String registry, String id) {
        Tool tool = loadTool(registry, id);
        validateToolNotNull(tool, id);
        return tool.isSymlink() ? loadToolScanResult(tool.getLink()) : loadToolScan(tool);
    }

    /**
     * Loads {@link ToolScanResult} for the specified tool
     * that contains information about scan result for each tool version
     * @param tool for which {@link ToolScanResult} will be loaded
     * @return a {@link ToolScanResult}
     */
    public ToolScanResult loadToolScanResult(Tool tool) {
        return tool.isSymlink() ? loadToolScanResult(tool.getLink()) : loadToolScan(tool);
    }

    private ToolScanResult loadToolScanResult(final Long toolId) {
        Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        return tool.isSymlink() ? loadToolScanResult(tool.getLink()) : loadToolScan(tool);
    }

    private ToolScanResult loadToolScan(final Tool tool) {
        ToolScanResult result = new ToolScanResult();
        result.setToolId(tool.getId());
        Map<String, ToolVersionScanResult> versionScanResults =
                toolVulnerabilityDao.loadAllToolVersionScans(tool.getId());
        for (String tag : loadTags(tool.getId())) {
            ToolVersionScanResult versionScan = getToolVersionScanResult(tool, versionScanResults, tag);
            result.getToolVersionScanResults().put(tag, versionScan);
        }
        return result;
    }

    /**
     * Cuts tag value from a image string. f.i. : repo/image:tag, image:tag
     * @param image the image, with or without a tag
     * @param defaultVersion the version to be used, if the image is specified without a tag: shall not be
     *                       empty, see {@link #resolveDefaultVersion(Tool)}
     * @return a docker tag for a tool: an image without a tag stands for the given default version
     */
    public String getTagFromImageName(final String image, final String defaultVersion) {
        Matcher matcher = REPOSITORY_AND_IMAGE.matcher(image);
        String imageWithTag;

        if (matcher.find()) {
            imageWithTag = matcher.group(2);
        } else {
            imageWithTag = image;
        }
        return findImageTag(imageWithTag).orElse(defaultVersion);
    }

    /**
     * @return a tool's version, which is used, if a tool's image is specified without a tag: the tool's
     * default version, or the "latest" one, if a default version is not set
     */
    public String resolveDefaultVersion(final Tool tool) {
        return StringUtils.hasText(tool.getDefaultVersion()) ? tool.getDefaultVersion() : LATEST_TAG;
    }

    /**
     * Resolves the digest, which a docker image tag points to.
     * <p>
     * The digest is resolved in the registry the given image names, so it always belongs to that repository.
     * A digest, which cannot be resolved, is not an error: an empty value is returned, and it is up to a caller
     * to fall back to the image tag.
     *
     * @param dockerImage    a docker image, in the registry/group/tool:tag form
     * @param defaultVersion default version tag of the corresponding tool
     * @return the digest, or an empty value if it cannot be resolved
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public Optional<String> resolveImageDigest(final String dockerImage, final String defaultVersion) {
        try {
            final Matcher matcher = REPOSITORY_AND_IMAGE.matcher(dockerImage);
            if (!matcher.find()) {
                LOGGER.warn("Digest of docker image {} is not resolved: it names no registry.", dockerImage);
                return Optional.empty();
            }
            final DockerRegistry registry = dockerRegistryManager.loadByNameOrId(matcher.group(1));
            if (registry == null) {
                LOGGER.warn("Digest of docker image {} is not resolved: its registry is not found.", dockerImage);
                return Optional.empty();
            }
            final String imageWithTag = matcher.group(2);
            final String image = getImageWithoutTag(imageWithTag);
            final String tag = getTagFromImageName(imageWithTag, defaultVersion);
            final Optional<String> digest = dockerRegistryManager.getDockerClient(registry, image)
                    .getManifest(registry, image, tag)
                    .map(ManifestV2::getDigest)
                    .filter(value -> DIGEST_PATTERN.matcher(value).matches());
            if (!digest.isPresent()) {
                LOGGER.warn("Digest of docker image {} is not resolved: the registry reports no valid digest.",
                        dockerImage);
            }
            return digest;
        } catch (RuntimeException e) {
            LOGGER.warn("Digest of docker image {} cannot be resolved. {}", dockerImage, e.getMessage());
            LOGGER.debug(e.getMessage(), e);
            return Optional.empty();
        }
    }

    public boolean isToolScanningEnabled() {
        return preferenceManager.getPreference(SystemPreferences.DOCKER_SECURITY_TOOL_SCAN_ENABLED);
    }

    /**
     * Checks that tool with specified image and registry doesn't exist in a database
     * @param image image name to be checked
     * @param registry registry name to be checked
     * @throws IllegalArgumentException if tool already exists
     */
    public void assertThatToolUniqueAcrossRegistries(String image, String registry) {
        List<Tool> conflictTools = toolDao.loadWithSameImageNameFromOtherRegistries(image, registry);
        Assert.isTrue(conflictTools.isEmpty(),
                      messageHelper.getMessage(MessageConstants.ERROR_TOOL_ALREADY_EXIST_IN_REGISTRY,
                            image, conflictTools.stream().map(Tool::getRegistry).findFirst().orElse("")));
    }

    public boolean isToolUniqueInRegistry(String image, Long registryId) {
        return toolDao.loadTool(registryId, getImageWithoutTag(image)) == null;
    }

    public boolean isToolUniqueInGroup(String image, Long groupId) {
        return !toolDao.loadToolByGroupAndImage(groupId, getImageWithoutTag(image)).isPresent();
    }

    public Optional<Tool> loadToolInGroup(String image, Long groupId) {
        return toolDao.loadToolByGroupAndImage(groupId, getImageWithoutTag(image));
    }

    public Pair<String, InputStream> loadToolIcon(long toolId) {
        return toolDao.loadIcon(toolId).orElseThrow(() -> new IllegalArgumentException(messageHelper.getMessage(
            MessageConstants.ERROR_TOOL_ICON_NOT_FOUND, toolId)));
    }

    /**
     * Updates an icon of a Tool, specified by ID
     * @param toolId an ID of a Tool, which icon to update
     * @param fileName a name of an icon file
     * @param image a byte content of a file
     * @return an ID of a newly created icon
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public long updateToolIcon(long toolId, String fileName, byte[] image) {
        Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        validateToolCanBeModified(tool);
        int allowedIconSize = preferenceManager.getPreference(SystemPreferences.MISC_MAX_TOOL_ICON_SIZE_KB) * KB_SIZE;
        Assert.isTrue(image.length <= allowedIconSize,
                      messageHelper.getMessage(MessageConstants.ERROR_TOOL_ICON_TOO_LARGE, image.length,
                                               allowedIconSize));
        return toolDao.updateIcon(toolId, FilenameUtils.getName(fileName), image);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void deleteToolIcon(long toolId) {
        Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        validateToolCanBeModified(tool);
        toolDao.deleteToolIcon(toolId);
    }

    public ToolDescription loadToolAttributes(Long toolId) {
        Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        return tool.isSymlink() ? loadToolAttributes(tool.getLink()) : loadToolAttributes(tool);
    }

    public ToolVersionAttributes loadToolVersionAttributes(final Long toolId, final String version) {
        final Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        return tool.isSymlink() ? loadToolVersionAttributes(tool.getLink(), version) :
                loadToolVersionAttributes(tool, version);
    }

    public ToolOSVersionExecutionPermit isToolOSVersionAllowed(final ToolOSVersion toolOSVersion) {
        final String allowedOSes = preferenceManager.getPreference(SystemPreferences.DOCKER_SECURITY_TOOL_OS);
        final String allowedWithWarningOSes = preferenceManager.getPreference(
                SystemPreferences.DOCKER_SECURITY_TOOL_OS_WITH_WARNING);
        boolean allowedWithWarning = toolOSVersion != null && toolOSVersion.isMatched(allowedWithWarningOSes);
        if (StringUtils.isEmpty(allowedOSes) || toolOSVersion == null) {
            return new ToolOSVersionExecutionPermit(true, allowedWithWarning);
        }
        return new ToolOSVersionExecutionPermit(
                toolOSVersion.isMatched(allowedOSes) || allowedWithWarning,
                allowedWithWarning
        );
    }

    /**
     * Deletes all previously found tool vulnerabilities and packages
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public void clearToolScan(final String registry, final String image, final String version) {
        Tool tool = loadTool(registry, image);
        validateToolNotNull(tool, image);
        validateToolCanBeModified(tool);
        deleteToolVersionScan(tool.getId(), version);
    }

    public long getCurrentImageSize(final String dockerImage) {
        LOGGER.info("Getting size of image {}", dockerImage);
        Tool tool = loadByNameOrId(dockerImage);
        validateToolNotNull(tool, dockerImage);
        return tool.isSymlink() ? getCurrentImageSize(tool.getLink()) : getCurrentImageSize(tool);
    }

    private long getCurrentImageSize(final Long toolId) {
        Tool tool = load(toolId);
        validateToolNotNull(tool, toolId);
        return getCurrentImageSize(tool);
    }

    private long getCurrentImageSize(final Tool tool) {
        DockerRegistry dockerRegistry = dockerRegistryManager.load(tool.getRegistryId());
        String imageWithoutTag = getImageWithoutTag(tool.getImage());
        String tag = getTagFromImageName(tool.getImage(), resolveDefaultVersion(tool));
        DockerClient dockerClient = dockerRegistryManager.getDockerClient(dockerRegistry,
                imageWithoutTag);
        try {
            ToolVersion toolVersion = dockerClient.getVersionAttributes(dockerRegistry,
                    imageWithoutTag, tag);
            if (Objects.isNull(toolVersion) || Objects.isNull(toolVersion.getSize())) {
                LOGGER.warn(messageHelper.getMessage(MessageConstants.ERROR_TOOL_VERSION_INVALID_SIZE,
                        tool.getImage()));
                return 0;
            }
            return toolVersion.getSize();
        } catch (IllegalArgumentException | DockerConnectionException e) {
            // an unavailable registry shall not fail an operation, that only adjusts a disk size by an image size
            LOGGER.error("An error occurred while getting image size: {} ", e.getMessage());
            return 0;
        }
    }

    /**
     * Creates a symlink for a tool by the given request.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Tool symlink(final ToolSymlinkRequest request) {
        Assert.notNull(request.toolId(), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_SYMLINK_SOURCE_TOOL_ID_MISSING));
        Assert.notNull(request.groupId(), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_SYMLINK_TARGET_GROUP_ID_MISSING));

        final Tool sourceTool = load(request.toolId());
        final ToolGroup targetGroup = toolGroupManager.load(request.groupId());

        Assert.notNull(sourceTool, messageHelper.getMessage(MessageConstants.ERROR_TOOL_SYMLINK_SOURCE_TOOL_NOT_FOUND,
                request.toolId()));
        Assert.notNull(targetGroup, messageHelper.getMessage(MessageConstants.ERROR_TOOL_SYMLINK_TARGET_GROUP_NOT_FOUND,
                request.groupId()));
        Assert.isTrue(!sourceTool.isSymlink(), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_SYMLINK_TARGET_SYMLINK));

        final String targetImage = getSymlinkTargetImage(sourceTool, targetGroup);

        Assert.isTrue(!Objects.equals(sourceTool.getToolGroupId(), targetGroup.getId()), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_ALREADY_EXIST, targetImage, targetGroup.getName()));
        Assert.isTrue(isToolUniqueInGroup(targetImage, targetGroup.getId()), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_ALREADY_EXIST, targetImage, targetGroup.getName()));

        final Tool tool = new Tool();
        tool.setImage(targetImage);
        tool.setParent(targetGroup);
        tool.setToolGroupId(targetGroup.getId());
        tool.setRegistryId(targetGroup.getRegistryId());
        tool.setLink(sourceTool.getId());
        tool.setOwner(authManager.getAuthorizedUser());
        tool.setCpu(sourceTool.getCpu());
        tool.setRam(sourceTool.getRam());

        toolDao.createTool(tool);

        return load(tool.getId());
    }

    public List<Tool> loadAllByRegistryAndImageIn(final Long registryId, final Set<String> images) {
        return toolDao.loadAllByRegistryAndImageIn(registryId, images);
    }

    private String getSymlinkTargetImage(final Tool sourceTool, final ToolGroup targetGroup) {
        return targetGroup.getName() + PATH_DELIMITER +
                toolGroupManager.getGroupAndTool(sourceTool.getImage()).getRight();
    }

    private ToolVersionScanResult getToolVersionScanResult(Tool tool,
                                                           Map<String, ToolVersionScanResult> versionScanResults,
                                                           String tag) {
        ToolVersionScanResult versionScan = versionScanResults.getOrDefault(tag, new ToolVersionScanResult(tag));
        return setExecutePermission(tool, tag, versionScan);
    }

    public ToolVersionScanResult setExecutePermission(final Tool tool,
                                                      final String tag,
                                                      final ToolVersionScanResult versionScan) {
        versionScan.setAllowedToExecute(toolScanManager.checkScan(tool, tag, versionScan).isAllowed());
        if (versionScan.getScanDate() != null) {
            int graceHours = preferenceManager.getPreference(SystemPreferences.DOCKER_SECURITY_TOOL_GRACE_HOURS);
            versionScan.setGracePeriod(
                    Date.from(versionScan.getScanDate().toInstant().plusSeconds(graceHours * SECONDS_IN_HOUR)));
        }
        return versionScan;
    }

    private boolean imageAndTagAreValid(final String imageWithTag) {
        final String[] imageWithTagArray = imageWithTag.split(TAG_DELIMITER);
        final int numberOfElements = imageWithTagArray.length;
        return !imageWithTag.endsWith(TAG_DELIMITER) && numberOfElements <= 2;
    }

    private Tool fetchTool(String registry, String image) {
        Long registryId = !StringUtils.isEmpty(registry)
                ? dockerRegistryManager.loadByNameOrId(registry).getId()
                : null;
        Tool tool = toolDao.loadTool(registryId, getImageWithoutTag(image));
        validateToolNotNull(tool, image);
        return tool;
    }

    private Optional<String> findImageTag(String imageWithTag) {
        String[] nameAndTag = imageWithTag.split(TAG_DELIMITER);
        if (nameAndTag.length == 2) {
            return Optional.of(nameAndTag[1]);
        } else {
            return Optional.empty();
        }
    }

    private void validateToolNotNull(final Tool tool, final long toolId) {
        Assert.notNull(tool, messageHelper.getMessage(MessageConstants.ERROR_TOOL_NOT_FOUND, toolId));
    }

    private void validateToolNotNull(final Tool tool, final String image) {
        Assert.notNull(tool, messageHelper.getMessage(MessageConstants.ERROR_TOOL_NOT_FOUND, image));
    }

    private void validateToolCanBeModified(final Tool tool) {
        Assert.isTrue(tool.isNotSymlink(), messageHelper.getMessage(
                MessageConstants.ERROR_TOOL_SYMLINK_MODIFICATION_NOT_SUPPORTED));
    }

    private void validateInstanceType(final Long toolId, final String instanceType) {
        Assert.isTrue(isInstanceTypeAllowed(toolId, instanceType),
                messageHelper.getMessage(MessageConstants.ERROR_INSTANCE_TYPE_IS_NOT_ALLOWED,
                        instanceType));
    }

    private boolean isInstanceTypeAllowed(final Long toolId, final String instanceType) {
        final ContextualPreferenceExternalResource resource =
                toolId != null
                        ? new ContextualPreferenceExternalResource(ContextualPreferenceLevel.TOOL, toolId.toString())
                        : null;
        return !StringUtils.hasText(instanceType)
                || instanceOfferManager.isToolInstanceAllowedInAnyRegion(instanceType, resource);
    }

    private ToolVersionAttributes loadToolVersionAttributes(final Tool tool, final String version) {
        final ToolVersionScanResult scanResult = toolVulnerabilityDao.loadToolVersionScan(tool.getId(), version)
                .orElseGet(() -> new ToolVersionScanResult(version));
        final ToolVersionScanResult vScanResult = setExecutePermission(tool, version, scanResult);
        return buildVersionAttributes(tool, version, vScanResult);
    }

    private ToolDescription loadToolAttributes(final Tool tool) {
        Map<String, ToolVersionScanResult> versionScanResults =
                toolVulnerabilityDao.loadAllToolVersionScans(tool.getId());
        ToolDescription toolDescription = new ToolDescription();
        toolDescription.setToolId(tool.getId());
        List<ToolVersionAttributes> versions = ListUtils
                .emptyIfNull(loadTags(tool.getId())).stream()
                .map(version -> {
                    ToolVersionScanResult vScanResult = getToolVersionScanResult(tool, versionScanResults, version);
                    return buildVersionAttributes(tool, version, vScanResult);
                })
                .collect(Collectors.toList());
        toolDescription.setVersions(versions);
        return toolDescription;
    }

    private ToolVersionAttributes buildVersionAttributes(final Tool tool,
                                                         final String version,
                                                         final ToolVersionScanResult vScanResult) {
        return ToolVersionAttributes.builder()
                .version(version)
                .attributes(getToolVersion(tool.getId(), version))
                .scanResult(ToolVersionScanResultView.from(vScanResult,
                        isToolOSVersionAllowed(vScanResult.getToolOSVersion())))
                .build();
    }

    private ToolVersion getToolVersion(Long toolId, String version) {
        return toolVersionManager.loadToolVersion(toolId, version);
    }

    public Optional<ToolVersion> findToolVersion(final Tool tool) {
        return toolVersionManager.findToolVersion(tool.getId(),
                getTagFromImageName(tool.getImage(), resolveDefaultVersion(tool)));
    }

    private Optional<ToolVersionScanResult> prepareToolVersionScanForUpdate(final Tool tool, final Long toolId,
                                                                            final String version) {
        validateToolNotNull(tool, toolId);
        validateToolCanBeModified(tool);
        final Optional<ToolVersionScanResult> toolVersionScanResult = loadToolVersionScan(tool, version);
        if (!toolVersionScanResult.isPresent()) {
            toolVulnerabilityDao.insertToolVersionScan(toolId, version, null, null, null, ToolScanStatus.NOT_SCANNED,
                    DateUtils.now(), new HashMap<>(), null, null, false);
        }
        return toolVersionScanResult;
    }
}
