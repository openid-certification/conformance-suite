package org.multipaz.testapp

import net.openid.conformance.util.EmulatedCredentialValidity
import net.openid.conformance.util.TestKeysAndCerts
import com.nimbusds.jose.jwk.JWK
import kotlinx.coroutines.runBlocking
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.io.bytestring.ByteString
import kotlinx.io.bytestring.encodeToByteString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.multipaz.cbor.*
import org.multipaz.cose.Cose
import org.multipaz.cose.CoseLabel
import org.multipaz.cose.CoseNumberLabel
import org.multipaz.credential.SecureAreaBoundCredential
import org.multipaz.crypto.*
import org.multipaz.document.Document
import org.multipaz.document.DocumentStore
import org.multipaz.document.buildDocumentStore
import org.multipaz.mdoc.devicesigned.DeviceNamespaces
import org.multipaz.documenttype.SingleDocumentCannedRequest
import org.multipaz.documenttype.DocumentType
import org.multipaz.documenttype.knowntypes.DrivingLicense
import org.multipaz.documenttype.knowntypes.EUPersonalID
import org.multipaz.documenttype.knowntypes.PhotoID
import org.multipaz.utopia.knowntypes.UtopiaMovieTicket
import org.multipaz.mdoc.credential.MdocCredential
import org.multipaz.mdoc.issuersigned.IssuerNamespaces
import org.multipaz.mdoc.issuersigned.buildIssuerNamespaces
import org.multipaz.mdoc.mso.MobileSecurityObject
import org.multipaz.mdoc.request.buildDeviceRequest
import org.multipaz.mdoc.response.DeviceResponse
import org.multipaz.mdoc.response.buildDeviceResponse
import org.multipaz.request.MdocRequestedClaim
import org.multipaz.revocation.RevocationStatus
import org.multipaz.sdjwt.SdJwt
import org.multipaz.sdjwt.credential.KeyBoundSdJwtVcCredential
import org.multipaz.sdjwt.credential.KeylessSdJwtVcCredential
import org.multipaz.prompt.Reason
import org.multipaz.securearea.CreateKeySettings
import org.multipaz.securearea.PassphraseConstraints
import org.multipaz.securearea.SecureArea
import org.multipaz.securearea.SecureAreaRepository
import org.multipaz.securearea.software.SoftwareCreateKeySettings
import org.multipaz.securearea.software.SoftwareSecureArea
import org.multipaz.storage.ephemeral.EphemeralStorage
import org.multipaz.util.Logger
import org.multipaz.util.truncateToWholeSeconds
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.toKotlinDuration

object TestAppUtils {
    private const val TAG = "TestAppUtils"

    // This domain is for MdocCredential using mdoc ECDSA/EdDSA authentication and requiring user authentication.
    const val CREDENTIAL_DOMAIN_MDOC_USER_AUTH = "mdoc_user_auth"

    // This domain is for MdocCredential using mdoc ECDSA/EdDSA authentication and not requiring user authentication.
    const val CREDENTIAL_DOMAIN_MDOC_NO_USER_AUTH = "mdoc_no_user_auth"

    // This domain is for MdocCredential using mdoc MAC authentication and requiring user authentication.
    const val CREDENTIAL_DOMAIN_MDOC_MAC_USER_AUTH = "mdoc_mac_user_auth"

    // This domain is for MdocCredential using mdoc MAC authentication and not requiring user authentication.
    const val CREDENTIAL_DOMAIN_MDOC_MAC_NO_USER_AUTH = "mdoc_mac_no_user_auth"

    // This domain is for KeyBoundSdJwtVcCredential and requiring user authentication.
    const val CREDENTIAL_DOMAIN_SDJWT_USER_AUTH = "sdjwt_user_auth"

    // This domain is for KeyBoundSdJwtVcCredential and not requiring user authentication.
    const val CREDENTIAL_DOMAIN_SDJWT_NO_USER_AUTH = "sdjwt_no_user_auth"

    // This domain is for KeylessSdJwtVcCredential
    const val CREDENTIAL_DOMAIN_SDJWT_KEYLESS = "sdjwt_keyless"

	/**
	 * The [namespace -> element identifiers] the mock wallet's document of the given docType
	 * carries, so a caller can choose a DCQL claim_sets option the document can satisfy.
	 *
	 * The store is provisioned afresh on every call: its credentials are only valid for a limited
	 * time, and a store left behind by an earlier presentation may hold none that is valid now.
	 */
	@Synchronized
	fun provisionedDataElements(docType: String): Map<String, Set<String>> {
		return runBlocking {
			documentStoreInit(null)
			val issuerSigned = Cbor.decode(mdocCredential(docType).issuerProvidedData.toByteArray())
			IssuerNamespaces.fromDataItem(issuerSigned["nameSpaces"]).data.mapValues { it.value.keys }
		}
	}

	private suspend fun mdocCredential(docType: String): MdocCredential {
		val docId = docTypeToDocumentId[docType]
			?: throw IllegalStateException("mock wallet has no document provisioned for docType $docType")
		val document = documentStore!!.lookupDocument(docId)
		return document!!.findCredential(
			CREDENTIAL_DOMAIN_MDOC_NO_USER_AUTH, Clock.System.now()
		) as MdocCredential
	}

	// documentStore and docTypeToDocumentId are process-wide singleton state that
	// documentStoreInit() replaces wholesale, so provisioning and the lookups that
	// follow it must run as one critical section across concurrently executing modules.
	//
	// revocationStatus, when set, is referenced from the MSO of every provisioned mdoc so the
	// verifier looks the presented credential up in that revocation list; when null the MSO
	// carries no status element, as ISO/IEC 18013-5 12.3.6.2 permits.
	@JvmOverloads
	@Synchronized
	fun generateDeviceResponse(
		sessionTranscript: ByteArray,
		requestedDocType: String? = null,
		requestedClaims: Map<String, Set<String>>? = null,
		revocationStatus: RevocationStatus? = null
	): ByteArray {
		return runBlocking {
			documentStoreInit(revocationStatus)
			generateEncodedDeviceResponse(sessionTranscript, requestedDocType, requestedClaims)
		}
	}

	suspend fun generateEncodedDeviceResponse(
		sessionTranscript: ByteArray,
		requestedDocType: String? = null,
		requestedClaims: Map<String, Set<String>>? = null
	): ByteArray {
		val effectiveDocType = requestedDocType ?: DrivingLicense.getDocumentType().mdocDocumentType!!.docType
		val credential = mdocCredential(effectiveDocType)

		val issuerSigned = Cbor.decode(credential.issuerProvidedData.toByteArray())
		var issuerNamespaces = IssuerNamespaces.fromDataItem(issuerSigned["nameSpaces"])
		val issuerAuthCoseSign1 = issuerSigned["issuerAuth"].asCoseSign1

		if (requestedClaims != null) {
			// Filter to the DCQL-requested (namespace, elementIdentifier) pairs. The returned
			// IssuerNamespaces retains the original IssuerSignedItem references, so MSO digests
			// over those items remain valid.
			val filterList = requestedClaims.flatMap { (ns, elems) ->
				elems.map {
					MdocRequestedClaim("", credential.docType, ns, it, false, JsonArray(emptyList()))
				}
			}
			issuerNamespaces = issuerNamespaces.filter(filterList)
		}

		val deviceKey = AsymmetricKey.anonymous(
			credential.secureArea, credential.alias, Reason.Unspecified
		)

		val deviceResponse = buildDeviceResponse(
			sessionTranscript = RawCbor(sessionTranscript),
			status = DeviceResponse.STATUS_OK,
		) {
			addDocument(
				docType = credential.docType,
				issuerAuth = issuerAuthCoseSign1,
				issuerNamespaces = issuerNamespaces,
				deviceNamespaces = DeviceNamespaces(emptyMap()),
				deviceKey = deviceKey,
			)
		}
		return Cbor.encode(deviceResponse.toDataItem())
	}
    fun generateEncodedDeviceRequest(
        request: SingleDocumentCannedRequest,
        encodedSessionTranscript: ByteArray,
        readerKey: EcPrivateKey,
        readerCert: X509Cert,
        readerRootCert: X509Cert,
    ): ByteArray {
        val mdocRequest = request.mdocRequest!!
        val itemsToRequest = mutableMapOf<String, MutableMap<String, Boolean>>()
        for (ns in mdocRequest.namespacesToRequest) {
            for ((de, intentToRetain) in ns.dataElementsToRequest) {
                itemsToRequest.getOrPut(ns.namespace) { mutableMapOf() }
                    .put(de.attribute.identifier, intentToRetain)
            }
        }

        val readerAsymmetricKey = AsymmetricKey.X509CertifiedExplicit(
            X509CertChain(listOf(readerCert, readerRootCert)),
            readerKey,
        )

        val deviceRequest = runBlocking {
            buildDeviceRequest(
                sessionTranscript = RawCbor(encodedSessionTranscript),
            ) {
                addDocRequest(
                    docType = mdocRequest.docType,
                    nameSpaces = itemsToRequest,
                    docRequestInfo = null,
                    readerKey = readerAsymmetricKey,
                )
            }
        }
        return Cbor.encode(deviceRequest.toDataItem())
    }

    fun generateEncodedSessionTranscript(
        encodedDeviceEngagement: ByteArray,
        handover: DataItem,
        eReaderKey: EcPublicKey
    ): ByteArray {
        val encodedEReaderKey = Cbor.encode(eReaderKey.toCoseKey().toDataItem())
        return Cbor.encode(
            buildCborArray {
                add(Tagged(Tagged.ENCODED_CBOR, Bstr(encodedDeviceEngagement)))
                add(Tagged(Tagged.ENCODED_CBOR, Bstr(encodedEReaderKey)))
                add(handover)
            }
        )
    }


    val provisionedDocumentTypes = listOf(
        DrivingLicense.getDocumentType(),
        PhotoID.getDocumentType(),
        EUPersonalID.getDocumentType(),
        UtopiaMovieTicket.getDocumentType()
    )

	var documentStore: DocumentStore? = null

	private suspend fun documentStoreInit(revocationStatus: RevocationStatus?) {
		docTypeToDocumentId.clear()
		val storage = EphemeralStorage()
		val softwareSecureArea = SoftwareSecureArea.create(storage)
		val secureAreaRepository: SecureAreaRepository = SecureAreaRepository.Builder()
			.add(softwareSecureArea)
			.build()
		documentStore = buildDocumentStore(
			storage = storage,
			secureAreaRepository = secureAreaRepository
		) {}

		// Document signer key with a runtime-minted DS certificate issued by the checked-in
		// IACA root — see TestKeysAndCerts for the ISO/IEC 18013-5 Annex B profile details.
		val dsKey = TestKeysAndCerts.documentSignerKey
		provisionTestDocuments(
			documentStore = documentStore!!,
			secureArea = softwareSecureArea,
			secureAreaCreateKeySettingsFunc = ::createKeySettings,
			dsKey = dsKey,
			deviceKeyAlgorithm = Algorithm.ESP256,
			deviceKeyMacAlgorithm = Algorithm.ECDH_P256,
			numCredentialsPerDomain = 1,
			revocationStatus = revocationStatus
		)
	}

	@JvmStatic
	fun convertToEcPrivateKey(jwk: JWK): EcPrivateKey {

		val key = jwk.toECKey().toECPrivateKey()
		val d = key.s.toByteArray()
		val pubKey = jwk.toECKey().toECPublicKey()
		val x = pubKey.w.affineX.toByteArray()
		val y = pubKey.w.affineY.toByteArray()

		return EcPrivateKeyDoubleCoordinate(EcCurve.P256, d, x, y)
	}
	fun createKeySettings(
		challenge: ByteString,
		algorithm: Algorithm,
		userAuthenticationRequired: Boolean,
		validFrom: Instant,
		validUntil: Instant
	): CreateKeySettings {
			return SoftwareCreateKeySettings.Builder()
				.setAlgorithm(algorithm)
				.setPassphraseRequired(userAuthenticationRequired, "1111", PassphraseConstraints.PIN_FOUR_DIGITS)
				.build()
	}
	val docTypeToDocumentId: MutableMap<String, String> = mutableMapOf()

	suspend fun provisionTestDocuments(
        documentStore: DocumentStore,
        secureArea: SecureArea,
        secureAreaCreateKeySettingsFunc: (
            challenge: ByteString,
            algorithm: Algorithm,
            userAuthenticationRequired: Boolean,
            validFrom: Instant,
            validUntil: Instant
        ) -> CreateKeySettings,
        dsKey: AsymmetricKey.X509Certified,
        deviceKeyAlgorithm: Algorithm,
        deviceKeyMacAlgorithm: Algorithm,
        numCredentialsPerDomain: Int,
        revocationStatus: RevocationStatus?,
    ) {
        require(deviceKeyAlgorithm.isSigning)
        require(deviceKeyMacAlgorithm == Algorithm.UNSET || deviceKeyMacAlgorithm.isKeyAgreement)
        provisionDocument(
            documentStore,
            secureArea,
            secureAreaCreateKeySettingsFunc,
            dsKey,
            deviceKeyAlgorithm,
            deviceKeyMacAlgorithm,
            numCredentialsPerDomain,
            DrivingLicense.getDocumentType(),
            "Erika",
            "Erika's Driving License",
            revocationStatus
        )
        provisionDocument(
            documentStore,
            secureArea,
            secureAreaCreateKeySettingsFunc,
            dsKey,
            deviceKeyAlgorithm,
            deviceKeyMacAlgorithm,
            numCredentialsPerDomain,
            PhotoID.getDocumentType(),
            "Erika",
            "Erika's Photo ID",
            revocationStatus
        )
        provisionDocument(
            documentStore,
            secureArea,
            secureAreaCreateKeySettingsFunc,
            dsKey,
            deviceKeyAlgorithm,
            deviceKeyMacAlgorithm,
            numCredentialsPerDomain,
            PhotoID.getDocumentType(),
            "Erika #2",
            "Erika's Photo ID #2",
            revocationStatus
        )
        provisionDocument(
            documentStore,
            secureArea,
            secureAreaCreateKeySettingsFunc,
            dsKey,
            deviceKeyAlgorithm,
            deviceKeyMacAlgorithm,
            numCredentialsPerDomain,
            EUPersonalID.getDocumentType(),
            "Erika",
            "Erika's EU PID",
            revocationStatus
        )
        provisionDocument(
            documentStore,
            secureArea,
            secureAreaCreateKeySettingsFunc,
            dsKey,
            deviceKeyAlgorithm,
            deviceKeyMacAlgorithm,
            numCredentialsPerDomain,
            UtopiaMovieTicket.getDocumentType(),
            "Erika",
            "Erika's Movie Ticket",
            revocationStatus
        )
    }

    // TODO: also provision SD-JWT credentials, if applicable
    private suspend fun provisionDocument(
        documentStore: DocumentStore,
        secureArea: SecureArea,
        secureAreaCreateKeySettingsFunc: (
            challenge: ByteString,
            algorithm: Algorithm,
            userAuthenticationRequired: Boolean,
            validFrom: Instant,
            validUntil: Instant
        ) -> CreateKeySettings,
        dsKey: AsymmetricKey.X509Certified,
        deviceKeyAlgorithm: Algorithm,
        deviceKeyMacAlgorithm: Algorithm,
        numCredentialsPerDomain: Int,
        documentType: DocumentType,
        givenNameOverride: String,
        displayName: String,
        revocationStatus: RevocationStatus?
    ): String {
        val document = documentStore.createDocument(
            displayName = displayName,
            typeDisplayName = documentType.displayName,
            cardArt = ByteString(),
        )

        val now = Clock.System.now().truncateToWholeSeconds()
        // The one hour backdate came from the multipaz test app code in
        // https://github.com/openwallet-foundation/multipaz/pull/814 with no stated reason. It
        // might be to allow for clock skew - and if it were removed we would still want to allow
        // for clock skew, as a verifier's clock may run behind ours. A real wallet is in any case
        // unlikely to present a credential its issuer minted only seconds earlier.
        val signedAt = now - 1.hours
        val validFrom =  now - 1.hours
        // The document's administrative validity (its expiry_date element) is a year; the MSO's own
        // validity may be shorter, as ISO/IEC 18013-5 9.1.2.4 NOTE 2 spells out, and is when the
        // MSO cannot be revoked - see EmulatedCredentialValidity.
        val expiryDate = now + 365.days
        val validUntil = if (revocationStatus != null) expiryDate
            else validFrom + EmulatedCredentialValidity.WITHOUT_REVOCATION_INFORMATION.toKotlinDuration()

        if (documentType.mdocDocumentType != null) {
            addMdocCredentials(
                document = document,
                documentType = documentType,
                secureArea = secureArea,
                secureAreaCreateKeySettingsFunc = secureAreaCreateKeySettingsFunc,
                deviceKeyAlgorithm = deviceKeyAlgorithm,
                deviceKeyMacAlgorithm = deviceKeyMacAlgorithm,
                signedAt = signedAt,
                validFrom = validFrom,
                validUntil = validUntil,
                expiryDate = expiryDate,
                dsKey = dsKey,
                numCredentialsPerDomain = numCredentialsPerDomain,
                givenNameOverride = givenNameOverride,
                revocationStatus = revocationStatus
            )
        }

        if (documentType.jsonDocumentType != null) {
            addSdJwtVcCredentials(
                document = document,
                documentType = documentType,
                secureArea = secureArea,
                secureAreaCreateKeySettingsFunc = secureAreaCreateKeySettingsFunc,
                deviceKeyAlgorithm = deviceKeyAlgorithm,
                signedAt = signedAt,
                validFrom = validFrom,
                validUntil = validUntil,
                dsKey = dsKey,
                numCredentialsPerDomain = numCredentialsPerDomain,
                givenNameOverride = givenNameOverride
            )
        }
        documentType.mdocDocumentType?.docType?.let {
            docTypeToDocumentId[it] = document.identifier
        }
		return document.identifier
    }

    private suspend fun addMdocCredentials(
        document: Document,
        documentType: DocumentType,
        secureArea: SecureArea,
        secureAreaCreateKeySettingsFunc: (
            challenge: ByteString,
            algorithm: Algorithm,
            userAuthenticationRequired: Boolean,
            validFrom: Instant,
            validUntil: Instant
        ) -> CreateKeySettings,
        deviceKeyAlgorithm: Algorithm,
        deviceKeyMacAlgorithm: Algorithm,
        signedAt: Instant,
        validFrom: Instant,
        validUntil: Instant,
        expiryDate: Instant,
        dsKey: AsymmetricKey.X509Certified,
        numCredentialsPerDomain: Int,
        givenNameOverride: String,
        revocationStatus: RevocationStatus?
    ) {
        // multipaz's EUPersonalID sample data uses attribute identifiers the PID Rulebook no longer
        // defines, so the PID gets the same attributes the emulated issuer mints.
        val issuerNamespaces = if (documentType.mdocDocumentType?.docType == EUPersonalID.EUPID_DOCTYPE) {
            VciMdocUtils.buildIssuerNamespacesForDocType(
                EUPersonalID.EUPID_DOCTYPE, signedAt, expiryDate,
                VciMdocUtils.subjectCountry(dsKey.certChain.certificates.first()) ?: "US")
        } else buildIssuerNamespaces {
            for ((nsName, ns) in documentType.mdocDocumentType?.namespaces!!) {
                addNamespace(nsName) {
                    for ((deName, de) in ns.dataElements) {
                        val sampleValue = de.attribute.sampleValueMdoc
                        if (sampleValue != null) {
                            val value = if (deName.startsWith("given_name")) {
                                Tstr(givenNameOverride)
                            } else {
                                sampleValue
                            }
                            addDataElement(deName, value)
                        } else {
                            // expected for e.g. the PhotoID biometric data groups (dg4..dg11)
                            Logger.d(TAG, "No sample value for data element $deName")
                        }
                    }
                }
            }
        }

        // Create authentication keys...
        for (domain in listOf(
            CREDENTIAL_DOMAIN_MDOC_USER_AUTH,
            CREDENTIAL_DOMAIN_MDOC_NO_USER_AUTH,
            CREDENTIAL_DOMAIN_MDOC_MAC_USER_AUTH,
            CREDENTIAL_DOMAIN_MDOC_MAC_NO_USER_AUTH
        )) {
            val userAuthenticationRequired = when (domain) {
                CREDENTIAL_DOMAIN_MDOC_USER_AUTH, CREDENTIAL_DOMAIN_MDOC_MAC_USER_AUTH -> true
                else -> false
            }
            val algorithm = when (domain) {
                CREDENTIAL_DOMAIN_MDOC_USER_AUTH -> deviceKeyAlgorithm
                CREDENTIAL_DOMAIN_MDOC_NO_USER_AUTH -> deviceKeyAlgorithm
                CREDENTIAL_DOMAIN_MDOC_MAC_USER_AUTH -> deviceKeyMacAlgorithm
                CREDENTIAL_DOMAIN_MDOC_MAC_NO_USER_AUTH ->  deviceKeyMacAlgorithm
                else -> throw IllegalStateException()
            }
            if (algorithm == Algorithm.UNSET) {
                continue
            }

            for (n in 1..numCredentialsPerDomain) {
                val mdocCredential = MdocCredential.create(
                    document = document,
                    asReplacementForIdentifier = null,
                    domain = domain,
                    secureArea = secureArea,
                    docType = documentType.mdocDocumentType!!.docType,
                    createKeySettings = secureAreaCreateKeySettingsFunc(
                        "Challenge".encodeToByteString(),
                        algorithm,
                        userAuthenticationRequired,
                        validFrom,
                        validUntil
                    )
                )

                // Generate an MSO and issuer-signed data for this authentication key.
                val mso = MobileSecurityObject(
                    version = "1.0",
                    docType = documentType.mdocDocumentType!!.docType,
                    signedAt = signedAt,
                    validFrom = validFrom,
                    validUntil = validUntil,
                    expectedUpdate = null,
                    digestAlgorithm = Algorithm.SHA256,
                    valueDigests = issuerNamespaces.getValueDigests(Algorithm.SHA256),
                    deviceKey = mdocCredential.getAttestation().publicKey as EcPublicKey,
                    revocationStatus = revocationStatus,
                )
                val taggedEncodedMso = Cbor.encode(Tagged(Tagged.ENCODED_CBOR, Bstr(Cbor.encode(mso.toDataItem()))))

                // IssuerAuth is a COSE_Sign1 where payload is MobileSecurityObjectBytes
                //
                // MobileSecurityObjectBytes = #6.24(bstr .cbor MobileSecurityObject)
                //
                val protectedHeaders = mapOf<CoseLabel, DataItem>(
                    Pair(
                        CoseNumberLabel(Cose.COSE_LABEL_ALG),
                        Algorithm.ES256.coseAlgorithmIdentifier!!.toDataItem()
                    )
                )
                val unprotectedHeaders = mapOf<CoseLabel, DataItem>(
                    Pair(
                        CoseNumberLabel(Cose.COSE_LABEL_X5CHAIN),
                        dsKey.certChain.toDataItem()
                    )
                )
                val encodedIssuerAuth = Cbor.encode(
                    Cose.coseSign1Sign(
                        dsKey,
                        taggedEncodedMso,
                        true,
                        protectedHeaders,
                        unprotectedHeaders
                    ).toDataItem()
                )
                val issuerProvidedAuthenticationData = Cbor.encode(
                    buildCborMap {
                        put("nameSpaces", issuerNamespaces.toDataItem())
                        put("issuerAuth", RawCbor(encodedIssuerAuth))
                    }
                )

                // Now that we have issuer-provided authentication data we certify the authentication key.
                mdocCredential.certify(
                    ByteString(issuerProvidedAuthenticationData)
                )
            }
        }

    }

    // Technically - according to RFC 7800 at least - SD-JWT could do MACing too but it would
    // need to be specced out in e.g. SD-JWT VC profile where to get the public key from the
    // recipient. So for now, we only support signing.
    //
    private suspend fun addSdJwtVcCredentials(
        document: Document,
        documentType: DocumentType,
        secureArea: SecureArea,
        secureAreaCreateKeySettingsFunc: (
            challenge: ByteString,
            algorithm: Algorithm,
            userAuthenticationRequired: Boolean,
            validFrom: Instant,
            validUntil: Instant
        ) -> CreateKeySettings,
        deviceKeyAlgorithm: Algorithm,
        signedAt: Instant,
        validFrom: Instant,
        validUntil: Instant,
        dsKey: AsymmetricKey,
        numCredentialsPerDomain: Int,
        givenNameOverride: String
    ) {
        if (documentType.jsonDocumentType == null) {
            return
        }

        val identityAttributes = buildJsonObject {
            for ((claimName, attribute) in documentType.jsonDocumentType!!.claims) {
                // Skip sub-claims (e.g. "address.street_address")
                if (claimName.contains('.')) {
                    continue
                }
                val sampleValue = attribute.sampleValueJson
                if (sampleValue != null) {
                    val value = if (claimName.startsWith("given_name")) {
                        JsonPrimitive(givenNameOverride)
                    } else {
                        sampleValue
                    }
                    put(claimName, value)
                } else {
                    Logger.d(TAG, "No sample value for claim $claimName")
                }
            }
        }

        val (domains, numCredentialsPerDomainAdj) = if (documentType.jsonDocumentType!!.keyBound) {
            Pair(listOf(CREDENTIAL_DOMAIN_SDJWT_USER_AUTH, CREDENTIAL_DOMAIN_SDJWT_NO_USER_AUTH), numCredentialsPerDomain)
        } else {
            // No point in having multiple credentials for keyless credentials..
            Pair(listOf(CREDENTIAL_DOMAIN_SDJWT_KEYLESS), 1)
        }
        for (domain in domains) {
            for (n in 1..numCredentialsPerDomainAdj) {
                val credential = if (documentType.jsonDocumentType!!.keyBound) {
                    val userAuthenticationRequired = (domain == CREDENTIAL_DOMAIN_SDJWT_USER_AUTH)
                    KeyBoundSdJwtVcCredential.create(
                        document = document,
                        asReplacementForIdentifier = null,
                        domain = domain,
                        secureArea = secureArea,
                        vct = documentType.jsonDocumentType!!.vct,
                        createKeySettings = secureAreaCreateKeySettingsFunc(
                            "Challenge".encodeToByteString(),
                            deviceKeyAlgorithm,
                            userAuthenticationRequired,
                            validFrom,
                            validUntil
                        )
                    )
                } else {
                    KeylessSdJwtVcCredential.create(
                        document = document,
                        asReplacementForIdentifier = null,
                        domain = domain,
                        vct = documentType.jsonDocumentType!!.vct,
                    )
                }

                val nonSdClaims = buildJsonObject {
                    put("iss", "https://example-issuer.com")
                    put("vct", credential.vct)
                    put("iat", signedAt.epochSeconds)
                    put("nbf", validFrom.epochSeconds)
                    put("exp", validUntil.epochSeconds)
                }
                val kbKey = (credential as? SecureAreaBoundCredential)?.getAttestation()?.publicKey
                val sdJwt = SdJwt.create(
                    issuerKey = dsKey,
                    kbKey = kbKey,
                    claims = identityAttributes,
                    nonSdClaims = nonSdClaims
                )
                credential.certify(
                    sdJwt.compactSerialization.encodeToByteString()
                )
            }
        }
    }

}
