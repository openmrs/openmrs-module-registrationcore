/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.registrationcore.api.search;

import org.apache.commons.lang.StringUtils;

/**
 * Field comparisons shared by the similar patient searches to fill in their
 * {@link FieldMatchResult}s.
 */
final class FieldComparisons {
	
	private FieldComparisons() {
	}
	
	/**
	 * @return MATCH if the stored gender is the searched one, ignoring case, DIFFERENT if it isn't, or
	 *         MISSING if none is stored
	 */
	static FieldMatchStatus compareGender(String searched, String stored) {
		if (StringUtils.isBlank(stored)) {
			return FieldMatchStatus.MISSING;
		}
		return searched.equalsIgnoreCase(stored) ? FieldMatchStatus.MATCH : FieldMatchStatus.DIFFERENT;
	}
	
	static boolean allBlank(String[] values) {
		for (String value : values) {
			if (!StringUtils.isBlank(value)) {
				return false;
			}
		}
		return true;
	}
	
	/**
	 * Compares the parts that were searched on, ignoring case.
	 *
	 * @param prefix for each part, whether a stored value that starts with the searched one agrees with
	 *            it, rather than only an equal one
	 * @return MATCH if every searched part is stored and equal, SIMILAR if at least one agrees,
	 *         DIFFERENT if none do, or MISSING if none of the searched parts is stored
	 */
	static FieldMatchStatus compareParts(String[] searched, String[] stored, boolean[] prefix) {
		int given = 0;
		int compared = 0;
		int equal = 0;
		int agree = 0;
		for (int i = 0; i < searched.length; i++) {
			if (StringUtils.isBlank(searched[i])) {
				continue;
			}
			given++;
			if (StringUtils.isBlank(stored[i])) {
				continue;
			}
			compared++;
			String value = searched[i].trim().toLowerCase();
			String storedValue = stored[i].trim().toLowerCase();
			if (storedValue.equals(value)) {
				equal++;
				agree++;
			} else if (prefix[i] && storedValue.startsWith(value)) {
				agree++;
			}
		}
		if (compared == 0) {
			return FieldMatchStatus.MISSING;
		}
		if (equal == given) {
			return FieldMatchStatus.MATCH;
		}
		return agree > 0 ? FieldMatchStatus.SIMILAR : FieldMatchStatus.DIFFERENT;
	}
	
	/**
	 * @return the closer of the two statuses (MATCH, then SIMILAR, DIFFERENT and MISSING), where null
	 *         means no status yet
	 */
	static FieldMatchStatus closer(FieldMatchStatus a, FieldMatchStatus b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		return a.ordinal() <= b.ordinal() ? a : b;
	}
}
