package org.randomcodemonkey.stacker.model;

import java.util.List;

/** Everything the UI renders, rebuilt by the inventory poller and pushed over SSE. */
public record Snapshot(
    String at,
    String error,
    List<StackView> stacks,
    List<ContainerInfo> containers,
    List<ImageInfo> images,
    List<VolumeInfo> volumes,
    List<NetworkInfo> networks) {}
