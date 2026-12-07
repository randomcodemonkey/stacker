package org.randomcodemonkey.stacker.model;

/** A named (non-anonymous) docker volume, with its size and owning stack when known. */
public record VolumeInfo(
    String name, String driver, String size, String mountpoint, String project, String stack, int links) {}
