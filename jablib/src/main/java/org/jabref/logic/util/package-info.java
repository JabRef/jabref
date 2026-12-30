/// Shared utilities for background work and other logic-layer services.
/// [org.jabref.logic.util.BackgroundTask] represents work submitted through
/// [org.jabref.logic.util.TaskExecutor]. [org.jabref.logic.util.SerialBackgroundTaskGroup]
/// coordinates cancellable tasks that share a resource.
@NullMarked
package org.jabref.logic.util;

import org.jspecify.annotations.NullMarked;
