package org.randomcodemonkey.stacker.docker;

/** A docker command failed, timed out or could not be started. */
public class DockerException extends RuntimeException {

  public DockerException(String message) {
    super(message);
  }
}
