package es.criosrango.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Store
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.criosrango.shared.account.AccountRepository
import es.criosrango.shared.model.CustomerAddress
import es.criosrango.shared.model.StoreShippingDestination
import es.criosrango.shared.model.supportedPaymentOptions
import es.criosrango.shared.model.consumerDiscount
import es.criosrango.shared.model.consumerLineTotal
import es.criosrango.shared.model.consumerTotal
import es.criosrango.shared.validateCheckoutAddress
import es.criosrango.shared.CHECKOUT_SPANISH_PROVINCES
import es.criosrango.shared.model.normalizePaymentGatewayIds
import es.criosrango.shared.model.rawPaymentGatewayIds
import es.criosrango.shared.model.consumerShipping
import es.criosrango.shared.model.consumerSubtotal
import es.criosrango.shared.checkoutFreeShippingProgress
import es.criosrango.shared.loyalty.LoyaltyRepository
import es.criosrango.shared.loyalty.LoyaltyReward
import es.criosrango.shared.resolveCouponPresentation

private val CheckoutUiGreen = Color(0xFF183B35)
private val CheckoutUiSoftGreen = Color(0xFFE4F1ED)
private val CheckoutUiBorder = Color(0x1A20241F)

@Composable
fun StoreCheckoutScreen(
    checkoutStore: StoreCheckoutStore,
    paymentStore: StorePaymentStore,
    accountRepository: AccountRepository,
    initialAddress: CustomerAddress? = null,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenPayment: (String) -> Unit,
    onManualOrderCompleted: () -> Unit = onBack,
    loyaltyRepository: LoyaltyRepository,
    walletEnabled: Boolean,
    cartQuantity: Int = 0,
    onSearch: () -> Unit = {},
    onCart: () -> Unit = {},
    showInlineCardSuccess: Boolean = true,
) {
    val checkout by checkoutStore.checkout.collectAsState()
    val cart by checkoutStore.cart.collectAsState()
    val phase by checkoutStore.phase.collectAsState()
    val error by checkoutStore.error.collectAsState()
    val accountAddress by checkoutStore.accountAddress.collectAsState()
    val createdOrder by checkoutStore.createdOrder.collectAsState()
    val stableCreatedOrder = createdOrder
    val paymentState by paymentStore.state.collectAsState()
    val postOrderState = resolveStoreCheckoutPostOrderState(stableCreatedOrder?.paymentMethod, stableCreatedOrder?.orderId, paymentState)
    val paymentError by paymentStore.error.collectAsState()
    var pendingRewards by remember { mutableStateOf<List<LoyaltyReward>>(emptyList()) }
    LaunchedEffect(walletEnabled) {
        pendingRewards = if (walletEnabled) runCatching { loyaltyRepository.getWallet().pendingRewards }.getOrDefault(emptyList()) else emptyList()
    }

    // Seed from any address already held by the store or the platform account adapter.
    // This keeps known customer data visible while the checkout quote is loading.
    val knownAddress = accountAddress ?: initialAddress
    var firstName by remember { mutableStateOf(knownAddress?.firstName.orEmpty()) }
    var lastName by remember { mutableStateOf(knownAddress?.lastName.orEmpty()) }
    var email by remember { mutableStateOf(knownAddress?.email.orEmpty()) }
    var phone by remember { mutableStateOf(knownAddress?.phone.orEmpty()) }
    var address by remember { mutableStateOf(knownAddress?.address1.orEmpty()) }
    var address2 by remember { mutableStateOf(knownAddress?.address2.orEmpty()) }
    var postcode by remember { mutableStateOf(knownAddress?.postcode.orEmpty()) }
    var city by remember { mutableStateOf(knownAddress?.city.orEmpty()) }
    var state by remember { mutableStateOf(knownAddress?.state.orEmpty()) }
    var country by remember { mutableStateOf(knownAddress?.country?.ifBlank { "ES" } ?: "ES") }
    var addressError by remember { mutableStateOf<String?>(null) }
    var selectedPayment by remember { mutableStateOf("") }
    var selectedShipping by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var countryOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { checkoutStore.load() }
    LaunchedEffect(accountAddress, initialAddress) {
        (accountAddress ?: initialAddress)?.let {
            firstName = it.firstName
            lastName = it.lastName
            email = it.email
            phone = it.phone
            address = it.address1
            address2 = it.address2
            postcode = it.postcode
            city = it.city
            state = it.state
            country = it.country.ifBlank { "ES" }
        }
    }

    // Payment gateways are sourced from the authoritative GET /checkout response.
    val paymentOptions = normalizePaymentGatewayIds(checkout?.rawPaymentGatewayIds().orEmpty())
    LaunchedEffect(paymentOptions) {
        if (selectedPayment !in paymentOptions.map { it.gatewayId }) {
            selectedPayment = paymentOptions.firstOrNull()?.gatewayId.orEmpty()
        }
    }
    val filteredShippingPackages = remember(cart.shippingRates, city, postcode, state, country) {
        filterStoreShippingPackagesForDestination(
            cart.shippingRates,
            StoreShippingDestination(city = city, postcode = postcode, state = state, country = country)
        )
    }
    LaunchedEffect(filteredShippingPackages) {
        val visibleRates = filteredShippingPackages.flatMap { pack ->
            pack.rates.map { pack.packageId to it.rateId }
        }
        val selected = filteredShippingPackages.flatMap { pack ->
            pack.rates.filter { it.selected }.map { pack.packageId to it.rateId }
        }.firstOrNull()
        val currentSelection = selectedShipping
        when {
            selected != null -> selectedShipping = selected
            currentSelection == null || currentSelection !in visibleRates -> selectedShipping = visibleRates.firstOrNull()
        }
    }

    LaunchedEffect(createdOrder?.orderId, createdOrder?.paymentMethod) {
        val order = createdOrder ?: return@LaunchedEffect
        if (order.paymentMethod.equals("cecabank_gateway", ignoreCase = true)) {
            paymentStore.startCardPayment(order)?.let { onOpenPayment(it) }
        }
    }

    val addressValue = CustomerAddress(
        firstName.trim(), lastName.trim(), email.trim(), phone.trim(),
        address.trim(), address2.trim(), postcode.trim(), city.trim(), state.trim().uppercase(), country.trim().uppercase()
    )
    val shippingOptions = filteredShippingPackages.flatMap { pack -> pack.rates.map { pack to it } }
    val paymentInProgress = paymentState in setOf(
        StoreCardPaymentState.OPENING,
        StoreCardPaymentState.WAITING_RETURN,
        StoreCardPaymentState.RECONCILING
    )
    val checkoutBusy = phase == StoreCheckoutPhase.LOADING || phase == StoreCheckoutPhase.CREATING_ORDER
    val checkoutBackAllowed = !checkoutBusy && !paymentInProgress
    IosBackHandler(IosBackPriority.CHECKOUT, canGoBack = checkoutBackAllowed, onBack = onBack)
    val freeShippingProgress = checkoutFreeShippingProgress(
        cart.totals.consumerSubtotal(),
        cart.totals.currencyMinorUnit
    )
    val freeShippingMessage = if (freeShippingProgress.reached) {
        "¡Ya tienes envío gratis!"
    } else {
        "Te faltan ${formatStorePrice(freeShippingProgress.remainingMinorUnits.toString(), cart.totals.currencyMinorUnit, cart.totals.currencySymbol)} para conseguir envío gratis"
    }

    val canSubmit = cart.items.isNotEmpty() &&
        phase == StoreCheckoutPhase.READY &&
        selectedShipping != null &&
        selectedPayment.isNotBlank() &&
        addressError == null &&
        createdOrder == null &&
        !paymentInProgress

    val layoutDirection = LocalLayoutDirection.current
    val effectivePadding = PaddingValues(
        start = padding.calculateStartPadding(layoutDirection),
        top = padding.calculateTopPadding(),
        end = padding.calculateEndPadding(layoutDirection),
        bottom = 0.dp
    )
    val existingContentBottomPadding = 40.dp
    val contentPaddingBottom =
        existingContentBottomPadding + padding.calculateBottomPadding()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(effectivePadding)
    ) {
        StoreGlobalTopBar(cartQuantity = cartQuantity, onSearch = onSearch, onCart = onCart)
        StoreCatalogHeader(title = "Finalizar compra", showBack = true, onBack = { if (checkoutBackAllowed) onBack() })
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                top = 8.dp,
                end = 20.dp,
                bottom = 0.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = CheckoutUiSoftGreen
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.LocalShipping,
                        contentDescription = null,
                        tint = CheckoutUiGreen,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = freeShippingMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CheckoutUiGreen
                    )
                }
            }
        }
        val earnedPoints = checkout?.extensions?.criosRango?.earnedPoints
        earnedPoints?.takeIf { it >= 0.0 }?.let { earnedPoints ->
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = CheckoutUiSoftGreen
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = CheckoutUiGreen,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Sumarás ${formatEarnedPoints(earnedPoints)} puntos con esta compra",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CheckoutUiGreen
                        )
                    }
                }
            }
        }
        if (cart.items.isEmpty() && phase != StoreCheckoutPhase.LOADING) item {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("El carrito está vacío", style = MaterialTheme.typography.titleMedium)
                    Text("Añade productos al carrito antes de continuar con la compra.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = CheckoutUiGreen, contentColor = Color.White)) { Text("Volver al carrito") }
                }
            }
        }
        item { CheckoutSection(1, "Entrega") }
        item { CheckoutField("Nombre", firstName) { firstName = it } }
        item { CheckoutField("Apellidos", lastName) { lastName = it } }
        item { CheckoutField("Email", email, KeyboardType.Email) { email = it } }
        item { CheckoutField("Teléfono", phone, KeyboardType.Phone) { phone = it } }
        item { CheckoutField("Dirección", address) { address = it } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                CheckoutProvinceSelector(state, modifier = Modifier.weight(1f)) { selected -> state = selected; city = ""; postcode = "" }
                CheckoutField("Localidad", city, modifier = Modifier.weight(1f)) { city = it }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                CheckoutField("Código postal", postcode, KeyboardType.Number, modifier = Modifier.weight(1f)) { postcode = it.filter(Char::isDigit).take(5) }
                CheckoutCountry(
                    value = country,
                    expanded = countryOpen,
                    onExpandedChange = { countryOpen = it },
                    onSelected = { country = it; countryOpen = false },
                    error = if (country == "ES") null else "Selecciona un país válido.",
                    modifier = Modifier.weight(1f)
                )
            }
        }
        addressError?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        item {
            Button(
                onClick = {
                    addressError = validateCheckoutAddress(addressValue)
                    if (addressError == null) checkoutStore.updateCustomer(addressValue)
                },
                enabled = phase != StoreCheckoutPhase.LOADING && phase != StoreCheckoutPhase.CREATING_ORDER,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CheckoutUiGreen, contentColor = Color.White)
            ) { Text("Consultar entrega") }
        }
        item { CheckoutSection(2, "Envío") }
        if (shippingOptions.isEmpty() && checkout != null) item { Text("No hay tarifas disponibles para esta dirección.") }
        if (shippingOptions.isNotEmpty()) item {
            CheckoutShippingCard(
                options = shippingOptions,
                selectedShipping = selectedShipping,
                onSelect = { packageId, rateId ->
                    selectedShipping = packageId to rateId
                    checkoutStore.selectShipping(packageId, rateId)
                }
            )
        }
        item { CheckoutSection(3, "Resumen") }
        item {
            CheckoutSummaryCard(
                cart = cart,
                checkoutBusy = checkoutBusy,
                shippingSelected = selectedShipping != null,
                pendingRewards = pendingRewards
            )
        }
        item { CheckoutSection(4, "Pago") }
        if (paymentOptions.isEmpty() && checkout != null) item { Text("No hay métodos de pago disponibles.") }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                border = BorderStroke(1.dp, CheckoutUiBorder)
            ) {
                Column(Modifier.fillMaxWidth().selectableGroup()) {
                    paymentOptions.forEachIndexed { index, option ->
                        val bizum = option.kind == es.criosrango.shared.model.CheckoutPaymentKind.BIZUM
                        val cod = option.gatewayId.equals("cod", ignoreCase = true)
                        CheckoutPaymentOption(
                            selected = selectedPayment == option.gatewayId,
                            title = when {
                                bizum -> "Bizum"
                                cod -> "En tienda"
                                else -> "Pago con tarjeta"
                            },
                            subtitle = when {
                                bizum -> "Recibirás las instrucciones de pago al finalizar el pedido"
                                cod -> "Paga en efectivo en la tienda"
                                else -> "Pago seguro con tarjeta"
                            },
                            icon = when {
                                bizum -> Icons.Outlined.AccountBalanceWallet
                                cod -> Icons.Outlined.Store
                                else -> Icons.Outlined.CreditCard
                            },
                            onClick = { selectedPayment = option.gatewayId }
                        )
                        if (index < paymentOptions.lastIndex) {
                            HorizontalDivider(color = CheckoutUiBorder.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }


        if (showInlineCardSuccess && paymentState == StoreCardPaymentState.PAID && postOrderState == StoreCheckoutPostOrderState.CARD_PAID) item {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = CheckoutUiSoftGreen) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pago confirmado", style = MaterialTheme.typography.titleMedium)
                    Text("Tu pedido se ha pagado correctamente.")
                }
            }
        }
        if (shouldShowStoreCheckoutPaymentRetry(postOrderState)) item {
            Text("El pago no se ha completado.", color = MaterialTheme.colorScheme.error)
            Button(
                onClick = {
                    checkoutStore.clearCreatedOrder()
                    paymentStore.clearForNewProcess()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = CheckoutUiGreen, contentColor = Color.White)
            ) { Text("Volver a intentarlo") }
        }
        if (!error.isNullOrBlank()) item {
            Text(error!!, color = MaterialTheme.colorScheme.error)
            TextButton(
                onClick = {
                    if (addressValue.firstName.isNotBlank() && addressValue.lastName.isNotBlank()) checkoutStore.updateCustomer(addressValue)
                    else checkoutStore.load()
                },
                enabled = !checkoutBusy && !paymentInProgress,
                colors = ButtonDefaults.textButtonColors(contentColor = CheckoutUiGreen)
            ) { Text("Reintentar checkout") }
        }
        if (!paymentError.isNullOrBlank() && postOrderState != StoreCheckoutPostOrderState.MANUAL_ORDER_CREATED) item {
            Text(paymentError!!, color = MaterialTheme.colorScheme.error)
            if (paymentState == StoreCardPaymentState.ERROR) {
                TextButton(onClick = paymentStore::retryReconciliation, colors = ButtonDefaults.textButtonColors(contentColor = CheckoutUiGreen)) { Text("Reintentar comprobación") }
            }
        }

        if (postOrderState != StoreCheckoutPostOrderState.MANUAL_ORDER_CREATED && createdOrder != null &&
            (paymentState == StoreCardPaymentState.OPENING ||
                paymentState == StoreCardPaymentState.WAITING_RETURN ||
                paymentState == StoreCardPaymentState.RECONCILING)
        ) {
            item {
                Text("Pasarela de pago", style = MaterialTheme.typography.titleLarge)
                Text(if (paymentState == StoreCardPaymentState.RECONCILING) "Comprobando el pago…" else "Abriendo Cecabank…")
            }
        }

        if (shouldShowStoreCheckoutPayCta(postOrderState)) item {
            Button(
                onClick = { if (canSubmit) checkoutStore.createOrder(addressValue, selectedPayment, selectedShipping!!.second) },
                enabled = canSubmit,
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(30.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CheckoutUiGreen,
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFFE0E0E0),
                    disabledContentColor = Color(0xFF777777)
                )
            ) {
                Text(
                    when {
                        phase == StoreCheckoutPhase.CREATING_ORDER -> "Creando pedido…"
                        paymentInProgress -> "Abriendo Cecabank…"
                        else -> "Realizar pedido"
                    }
                )
            }
        }
        item {
            Spacer(
                Modifier.height(contentPaddingBottom)
            )
        }
        }
        }
    }
    }

    if (postOrderState == StoreCheckoutPostOrderState.MANUAL_ORDER_CREATED && stableCreatedOrder?.orderId != null) {
        val orderId = stableCreatedOrder.orderId!!
        val closeBizumConfirmation = {
            checkoutStore.clearCreatedOrder()
            onManualOrderCompleted()
        }
        IosBackHandler(IosBackPriority.OVERLAY, onBack = closeBizumConfirmation)
        AlertDialog(
            onDismissRequest = closeBizumConfirmation,
            title = { Text("Pedido recibido") },
            text = {
                Text(
                    "Tu pedido #$orderId ha sido recibido.\n\n" +
                        "Realiza el pago por Bizum al 679 97 28 88 y utiliza el número de pedido como referencia de pago.\n\n" +
                        "Tu pedido no se procesará hasta que se haya recibido el importe."
                )
            },
            confirmButton = {
                TextButton(onClick = closeBizumConfirmation) { Text("Seguir comprando") }
            }
        )
    }
}

@Composable
private fun CheckoutField(
    label: String,
    value: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier
            .fillMaxWidth().heightIn(min = 58.dp),
        label = { Text(label, fontSize = 13.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
        singleLine = true,
        colors = checkoutFieldColors()
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutProvinceSelector(selectedCode: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = CHECKOUT_SPANISH_PROVINCES.firstOrNull { it.code == selectedCode }?.name.orEmpty()
    Column(modifier = modifier.fillMaxWidth()) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                label = { Text("Provincia", fontSize = 13.sp) }, value = selectedName, onValueChange = {}, readOnly = true,
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth().heightIn(min = 58.dp),
                textStyle = MaterialTheme.typography.bodyLarge, singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                colors = checkoutFieldColors(), shape = RoundedCornerShape(3.dp)
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                CHECKOUT_SPANISH_PROVINCES.distinctBy { it.code }.forEach { province ->
                    DropdownMenuItem(text = { Text(province.name) }, onClick = { expanded = false; onSelect(province.code) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutCountry(
    value: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelected: (String) -> Unit,
    error: String?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = onExpandedChange, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                label = { Text("País", fontSize = 13.sp) }, value = if (value == "ES") "España" else value,
                onValueChange = {}, readOnly = true,
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth().heightIn(min = 58.dp),
                textStyle = MaterialTheme.typography.bodyLarge, singleLine = true, isError = error != null,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                colors = checkoutFieldColors(), shape = RoundedCornerShape(3.dp)
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
                DropdownMenuItem(text = { Text("España") }, onClick = { onSelected("ES") })
            }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun checkoutFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFF183B35), unfocusedBorderColor = Color(0xFF8A858A),
    focusedLabelColor = Color(0xFF183B35), unfocusedLabelColor = Color(0xFF777277), cursorColor = Color(0xFF183B35)
)


@Composable
private fun CheckoutShippingCard(
    options: List<Pair<es.criosrango.shared.model.StoreShippingPackage, es.criosrango.shared.model.StoreShippingOption>>,
    selectedShipping: Pair<Int, String>?,
    onSelect: (Int, String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, CheckoutUiBorder)
    ) {
        Column(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, pair ->
                val pack = pair.first
                val rate = pair.second
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable { onSelect(pack.packageId, rate.rateId) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedShipping == (pack.packageId to rate.rateId),
                        onClick = { onSelect(pack.packageId, rate.rateId) },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = CheckoutUiGreen,
                            unselectedColor = Color(0xFF777277)
                        )
                    )
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(resolveShippingPresentationName(rate.methodId, rate.rateId, rate.name))
                        Text(
                            if (rate.price.toLongOrNull() == 0L) "Gratis"
                            else formatStorePrice(rate.price, rate.currencyMinorUnit, rate.currencySymbol),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (index < options.lastIndex) {
                    HorizontalDivider(color = CheckoutUiBorder.copy(alpha = 0.7f))
                }
            }
        }
    }
}

@Composable
private fun CheckoutSummaryCard(
    cart: es.criosrango.shared.model.StoreCart,
    checkoutBusy: Boolean,
    shippingSelected: Boolean,
    pendingRewards: List<LoyaltyReward>
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, CheckoutUiBorder)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            cart.items.forEachIndexed { index, line ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(normalizeWooPlainText(line.name), Modifier.weight(1f))
                        Text(
                            formatStorePrice(line.consumerLineTotal(), cart.totals.currencyMinorUnit, cart.totals.currencySymbol),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    line.variation.forEach { variation ->
                        Text(
                            "${normalizeWooPlainText(variation.attribute)}: ${normalizeWooPlainText(variation.value)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Cantidad: ${line.quantity}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (index < cart.items.lastIndex) HorizontalDivider(color = CheckoutUiBorder.copy(alpha = 0.7f))
            }
            HorizontalDivider(color = CheckoutUiBorder)
            CheckoutAmount(
                "Subtotal",
                formatStorePrice(cart.totals.consumerSubtotal(), cart.totals.currencyMinorUnit, cart.totals.currencySymbol)
            )
            if (cart.coupons.isNotEmpty()) {
                cart.coupons.forEach { coupon ->
                    Text(
                        resolveCouponPresentation(coupon, pendingRewards).title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val discount = cart.totals.consumerDiscount()
            if (discount.toLongOrNull()?.let { it > 0L } == true) {
                CheckoutAmount(
                    "Descuentos",
                    "-" + formatStorePrice(discount, cart.totals.currencyMinorUnit, cart.totals.currencySymbol)
                )
            }
            if (shippingSelected) {
                val shipping = cart.totals.consumerShipping()
                CheckoutAmount(
                    "Envío",
                    when {
                        checkoutBusy -> "Calculando…"
                        shipping == null -> "Pendiente"
                        shipping == "0" -> "Gratis"
                        else -> formatStorePrice(shipping, cart.totals.currencyMinorUnit, cart.totals.currencySymbol)
                    }
                )
            }
            CheckoutAmount(
                "Total",
                formatStorePrice(cart.totals.consumerTotal(), cart.totals.currencyMinorUnit, cart.totals.currencySymbol),
                true
            )
            Text(
                "(incluye ${formatStorePrice(cart.totals.totalTax, cart.totals.currencyMinorUnit, cart.totals.currencySymbol)} Impuestos)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CheckoutPaymentOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = CheckoutUiGreen,
                unselectedColor = Color(0xFF777277)
            )
        )
        Spacer(Modifier.width(10.dp))
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = null,
            tint = CheckoutUiGreen,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Color(0xFF303030))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF999399))
        }
    }
}

@Composable
private fun CheckoutSection(number: Int, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(50)).background(CheckoutUiGreen), contentAlignment = Alignment.Center) {
            Text(number.toString(), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = CheckoutUiGreen)
    }
}

@Composable
private fun CheckoutAmount(label: String, value: String, strong: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontWeight = if (strong) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
        Text(value, fontWeight = if (strong) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
    }
}

private fun formatEarnedPoints(points: Double): String =
    if (points % 1.0 == 0.0) points.toLong().toString()
    else points.toString().replace('.', ',')

private fun pow10(exponent: Int): Long = (1..exponent.coerceAtLeast(0)).fold(1L) { acc, _ -> acc * 10L }
