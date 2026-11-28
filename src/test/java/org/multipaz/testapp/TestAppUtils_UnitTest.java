package org.multipaz.testapp;

import org.junit.jupiter.api.Test;
import org.multipaz.document.DocumentStore;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

public class TestAppUtils_UnitTest {

	private static final String MDL_DOCTYPE = "org.iso.18013.5.1.mDL";

	private static final String MDL_NAMESPACE = "org.iso.18013.5.1";

	private static final byte[] SESSION_TRANSCRIPT = {(byte) 0x80};

	/**
	 * The credentials in the store expire, so the data elements must never be read from a store
	 * an earlier call left behind.
	 */
	@Test
	public void provisionedDataElements_doesNotReuseAnEarlierStore() {
		TestAppUtils testAppUtils = TestAppUtils.INSTANCE;
		testAppUtils.generateDeviceResponse(SESSION_TRANSCRIPT, MDL_DOCTYPE);
		DocumentStore earlierStore = testAppUtils.getDocumentStore();

		Map<String, Set<String>> elements = testAppUtils.provisionedDataElements(MDL_DOCTYPE);

		assertThat(testAppUtils.getDocumentStore()).isNotSameAs(earlierStore);
		assertThat(elements.get(MDL_NAMESPACE)).contains("family_name");
	}

	@Test
	public void provisionedDataElements_provisionsWhenThereIsNoStoreYet() {
		TestAppUtils testAppUtils = TestAppUtils.INSTANCE;
		testAppUtils.setDocumentStore(null);

		Map<String, Set<String>> elements = testAppUtils.provisionedDataElements(MDL_DOCTYPE);

		assertThat(elements.get(MDL_NAMESPACE)).contains("family_name");
	}
}
