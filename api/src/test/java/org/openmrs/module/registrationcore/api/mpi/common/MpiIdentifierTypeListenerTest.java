/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.registrationcore.api.mpi.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.openmrs.module.registrationcore.api.mpi.common.MpiIdentifierTypeListener.DEFAULT_MPI_IDENTIFIER_TYPE_UUID;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.GlobalProperty;
import org.openmrs.PatientIdentifierType;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.PatientService;
import org.openmrs.api.context.Context;
import org.openmrs.module.registrationcore.RegistrationCoreConstants;
import org.openmrs.module.registrationcore.api.BaseRegistrationCoreSensitiveTest;

public class MpiIdentifierTypeListenerTest extends BaseRegistrationCoreSensitiveTest {
	
	private static final String MPI_IMPLEMENTATION = "registrationcore.mpi.implementation.PixPdq";
	
	private AdministrationService administrationService;
	
	private PatientService patientService;
	
	@Before
	public void setUp() {
		administrationService = Context.getAdministrationService();
		patientService = Context.getPatientService();
		setGlobalProperty(RegistrationCoreConstants.GP_MPI_PERSON_IDENTIFIER_TYPE_UUID, DEFAULT_MPI_IDENTIFIER_TYPE_UUID);
	}
	
	@Test
	public void createDefaultIdentifierTypeIfNeeded_shouldNotCreateTheTypeWhenNoMpiIsConfigured() {
		MpiIdentifierTypeListener.createDefaultIdentifierTypeIfNeeded();
		
		assertThat(patientService.getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID), is(nullValue()));
	}
	
	@Test
	public void createDefaultIdentifierTypeIfNeeded_shouldCreateTheTypeWhenAnMpiIsConfigured() {
		setGlobalProperty(RegistrationCoreConstants.GP_MPI_IMPLEMENTATION, MPI_IMPLEMENTATION);
		
		MpiIdentifierTypeListener.createDefaultIdentifierTypeIfNeeded();
		
		PatientIdentifierType identifierType = patientService
		        .getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID);
		assertThat(identifierType, is(notNullValue()));
		assertThat(identifierType.getName(), is(MpiIdentifierTypeListener.DEFAULT_MPI_IDENTIFIER_TYPE_NAME));
		assertThat(identifierType.getRequired(), is(false));
		assertThat(identifierType.getLocationBehavior(), is(PatientIdentifierType.LocationBehavior.NOT_USED));
	}
	
	@Test
	public void createDefaultIdentifierTypeIfNeeded_shouldNotCreateTheTypeWhenAnotherTypeIsConfiguredForTheMpi() {
		setGlobalProperty(RegistrationCoreConstants.GP_MPI_PERSON_IDENTIFIER_TYPE_UUID,
		    "1a339fe9-38bc-4ab3-b180-320988c0b968");
		setGlobalProperty(RegistrationCoreConstants.GP_MPI_IMPLEMENTATION, MPI_IMPLEMENTATION);
		
		MpiIdentifierTypeListener.createDefaultIdentifierTypeIfNeeded();
		
		assertThat(patientService.getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID), is(nullValue()));
	}
	
	@Test
	public void createDefaultIdentifierTypeIfNeeded_shouldLeaveARetiredTypeRetired() {
		setGlobalProperty(RegistrationCoreConstants.GP_MPI_IMPLEMENTATION, MPI_IMPLEMENTATION);
		MpiIdentifierTypeListener.createDefaultIdentifierTypeIfNeeded();
		PatientIdentifierType identifierType = patientService
		        .getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID);
		patientService.retirePatientIdentifierType(identifierType, "not used");
		
		MpiIdentifierTypeListener.createDefaultIdentifierTypeIfNeeded();
		
		assertThat(patientService.getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID).getRetired(), is(true));
	}
	
	@Test
	public void globalPropertyChanged_shouldCreateTheTypeWhenAnAdminEnablesTheMpi() {
		administrationService
		        .saveGlobalProperty(new GlobalProperty(RegistrationCoreConstants.GP_MPI_IMPLEMENTATION, MPI_IMPLEMENTATION));
		
		assertThat(patientService.getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID), is(notNullValue()));
	}
	
	@Test
	public void globalPropertyChanged_shouldNotCreateTheTypeWhenTheMpiIsSetToBlank() {
		administrationService.saveGlobalProperty(new GlobalProperty(RegistrationCoreConstants.GP_MPI_IMPLEMENTATION, ""));
		
		assertThat(patientService.getPatientIdentifierTypeByUuid(DEFAULT_MPI_IDENTIFIER_TYPE_UUID), is(nullValue()));
	}
	
	private void setGlobalProperty(String property, String value) {
		GlobalProperty globalProperty = administrationService.getGlobalPropertyObject(property);
		if (globalProperty == null) {
			globalProperty = new GlobalProperty(property, value);
		} else {
			globalProperty.setPropertyValue(value);
		}
		administrationService.saveGlobalProperty(globalProperty);
	}
}
