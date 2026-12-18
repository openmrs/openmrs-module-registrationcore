/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.registrationcore.web.rest;

import java.util.Collections;
import java.util.Date;
import java.util.function.Function;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Patient;
import org.openmrs.Person;
import org.openmrs.PersonAddress;
import org.openmrs.PersonName;
import org.openmrs.module.webservices.rest.web.ConversionUtil;
import org.openmrs.module.webservices.rest.web.response.ConversionException;

/**
 * Reads the typed patient details that {@link PatientsBySimilarPatientSearchHandler} and
 * {@link PatientMatchController} take as request parameters.
 */
final class SimilarPatientSearchParameters {
	
	private static final String GIVENNAME = "givenname";
	
	private static final String FAMILYNAME = "familyname";
	
	private static final String MIDDLENAME = "middlename";
	
	private static final String GENDER = "gender";
	
	private static final String BIRTHDATE = "birthdate";
	
	private static final String ADDRESS_1 = "address1";
	
	private static final String ADDRESS_2 = "address2";
	
	private static final String CITY = "city";
	
	private static final String POSTALCODE = "postalcode";
	
	private static final String COUNTRY = "country";
	
	private static final String STATE = "state";
	
	/** The names of all parameters that {@link #toPatient} reads. */
	static final String[] NAMES = { GIVENNAME, FAMILYNAME, MIDDLENAME, GENDER, BIRTHDATE, ADDRESS_1, ADDRESS_2, CITY,
	        POSTALCODE, COUNTRY, STATE };
	
	private SimilarPatientSearchParameters() {
	}
	
	/**
	 * Builds an unsaved patient from the typed name, gender, birthdate and address. It does not set
	 * birthdateEstimated.
	 *
	 * @param parameter returns the value of a request parameter, or null if it is absent
	 * @throws ConversionException if the birthdate cannot be parsed
	 */
	static Patient toPatient(Function<String, String> parameter) {
		Person person = new Person();
		PersonName personName = new PersonName();
		personName.setGivenName(parameter.apply(GIVENNAME));
		personName.setMiddleName(parameter.apply(MIDDLENAME));
		personName.setFamilyName(parameter.apply(FAMILYNAME));
		person.setNames(Collections.singleton(personName));
		PersonAddress address = new PersonAddress();
		address.setAddress1(parameter.apply(ADDRESS_1));
		address.setAddress2(parameter.apply(ADDRESS_2));
		address.setCityVillage(parameter.apply(CITY));
		address.setCountry(parameter.apply(COUNTRY));
		address.setPostalCode(parameter.apply(POSTALCODE));
		address.setStateProvince(parameter.apply(STATE));
		person.setAddresses(Collections.singleton(address));
		person.setGender(parameter.apply(GENDER));
		person.setBirthdate(parseBirthdate(parameter.apply(BIRTHDATE)));
		return new Patient(person);
	}
	
	/**
	 * Converts the birthdate with the REST module's date conversion.
	 * 
	 * @return the date, or null if the value is blank
	 * @throws ConversionException if the value has no supported date format
	 */
	private static Date parseBirthdate(String value) {
		return StringUtils.isBlank(value) ? null : (Date) ConversionUtil.convert(value, Date.class);
	}
}
