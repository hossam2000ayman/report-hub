/**
 * Cross-cutting code: problem+json errors, time, security configuration.
 *
 * <p>An open module (decision P-2): every module may use its subpackages, e.g. throw {@code
 * shared.error.ApiException}.
 */
@ApplicationModule(type = ApplicationModule.Type.OPEN)
package dev.hossam.reporthub.shared;

import org.springframework.modulith.ApplicationModule;
