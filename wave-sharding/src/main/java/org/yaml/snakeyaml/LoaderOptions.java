package org.yaml.snakeyaml;

import org.yaml.snakeyaml.inspector.TagInspector;

/**
 * Compatibility bridge for {@code LoaderOptions} adding SnakeYAML 2.x {@link TagInspector}
 * support while preserving the full SnakeYAML 1.33 API surface required by ShardingSphere 5.3.2.
 */
public class LoaderOptions {

    private boolean allowDuplicateKeys = true;
    private boolean wrappedToRootException = false;
    private int maxAliasesForCollections = 50;
    private boolean allowRecursiveKeys = false;
    private boolean processComments = false;
    private boolean enumCaseSensitive = true;
    private int nestingDepthLimit = 50;
    private int codePointLimit = 3 * 1024 * 1024;
    private TagInspector tagInspector = tag -> false;

    public final boolean isAllowDuplicateKeys() {
        return allowDuplicateKeys;
    }

    public void setAllowDuplicateKeys(boolean allowDuplicateKeys) {
        this.allowDuplicateKeys = allowDuplicateKeys;
    }

    public final boolean isWrappedToRootException() {
        return wrappedToRootException;
    }

    public void setWrappedToRootException(boolean wrappedToRootException) {
        this.wrappedToRootException = wrappedToRootException;
    }

    public final int getMaxAliasesForCollections() {
        return maxAliasesForCollections;
    }

    public void setMaxAliasesForCollections(int maxAliasesForCollections) {
        this.maxAliasesForCollections = maxAliasesForCollections;
    }

    public void setAllowRecursiveKeys(boolean allowRecursiveKeys) {
        this.allowRecursiveKeys = allowRecursiveKeys;
    }

    public final boolean getAllowRecursiveKeys() {
        return allowRecursiveKeys;
    }

    public LoaderOptions setProcessComments(boolean processComments) {
        this.processComments = processComments;
        return this;
    }

    public final boolean isProcessComments() {
        return processComments;
    }

    public final boolean isEnumCaseSensitive() {
        return enumCaseSensitive;
    }

    public void setEnumCaseSensitive(boolean enumCaseSensitive) {
        this.enumCaseSensitive = enumCaseSensitive;
    }

    public final int getNestingDepthLimit() {
        return nestingDepthLimit;
    }

    public void setNestingDepthLimit(int nestingDepthLimit) {
        this.nestingDepthLimit = nestingDepthLimit;
    }

    public final int getCodePointLimit() {
        return codePointLimit;
    }

    public void setCodePointLimit(int codePointLimit) {
        this.codePointLimit = codePointLimit;
    }

    public TagInspector getTagInspector() {
        return tagInspector;
    }

    public void setTagInspector(TagInspector tagInspector) {
        this.tagInspector = tagInspector;
    }
}
