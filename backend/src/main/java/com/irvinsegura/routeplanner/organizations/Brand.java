package com.irvinsegura.routeplanner.organizations;

import java.net.URI;

/**
 * How the organization looks to its customers.
 *
 * @param color   a hex color such as {@code #1a56db}, or null for the platform's blue
 * @param logoUrl a link that shows the logo for a while (it expires), or null without a logo
 */
public record Brand(String color, URI logoUrl) {
}
