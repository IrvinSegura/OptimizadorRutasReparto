package com.irvinsegura.routeplanner.planning.domain.port;

import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.DocumentRequest;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RenderedDocument;

/**
 * Turns route sheets and load manifests into a printable file, in the organization's language.
 */
public interface RouteDocumentRenderer {

    RenderedDocument render(DocumentRequest request);
}
