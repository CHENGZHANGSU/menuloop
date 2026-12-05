/**
 * English copy - the single source of user-facing strings (requirement I03).
 *
 * Iron rule: no Chinese string may appear in any component. Keeping every label
 * here means the "is the UI fully English?" check is one file, not thirteen.
 *
 * Structure mirrors the screens (UI01-UI13) so a view imports exactly one branch.
 * Placeholders use `{name}` and are filled by `format()` below.
 */

export const t = {
  app: {
    name: 'MenuLoop',
    tagline: 'Your family menu decision hub',
  },

  common: {
    save: 'Save',
    cancel: 'Cancel',
    close: 'Close',
    confirm: 'Confirm',
    delete: 'Delete',
    edit: 'Edit',
    add: 'Add',
    remove: 'Remove',
    search: 'Search',
    filter: 'Filter',
    clear: 'Clear',
    back: 'Back',
    next: 'Next',
    done: 'Done',
    retry: 'Retry',
    refresh: 'Refresh',
    loading: 'Loading...',
    saving: 'Saving...',
    submitting: 'Submitting...',
    optional: 'Optional',
    required: 'Required',
    yes: 'Yes',
    no: 'No',
    none: 'None',
    all: 'All',
    unknown: 'Unknown',
    minutes: '{count} min',
    days: '{count} days',
    today: 'Today',
    tomorrow: 'Tomorrow',
  },

  nav: {
    home: 'Home',
    fridge: 'Fridge',
    menu: 'Menu',
    shopping: 'Shopping',
    family: 'Family',
    logout: 'Log out',
    settings: 'Settings',
  },

  // -----------------------------------------------------------------
  // App shell - contract 12 section3 (sidebar >=690px / bottom tabs <690px).
  //
  // The five entries and their labels come from the prototype's own nav
  // bar (every screen): Home / Fridge / Meals / Shop / Family. They are
  // deliberately NOT merged into `nav` above: `nav.menu` means the "Menu"
  // screen family (UI05-UI08), while the shell's third tab is "Meals",
  // which is the label the prototype shows. Keeping both avoids silently
  // relabelling an existing key some other view already reads.
  // -----------------------------------------------------------------
  shell: {
    navLabel: 'Primary',
    nav: {
      home: 'Home',
      fridge: 'Fridge',
      meals: 'Meals',
      shop: 'Shop',
      family: 'Family',
    },
    back: 'Go back',
    household: 'Household',
    logOut: 'Log out',
    loggingOut: 'Signing out...',
    logOutFailed: 'Could not sign out.',
    skipToContent: 'Skip to content',
    settingsLink: 'Open settings',
  },

  auth: {
    loginTitle: 'Log in',
    loginSubtitle: 'Welcome back to MenuLoop',
    registerTitle: 'Create account',
    registerSubtitle: 'Join your family on MenuLoop',
    username: 'Username',
    usernamePlaceholder: 'Enter your username',
    password: 'Password',
    passwordPlaceholder: 'Enter your password',
    nickname: 'Nickname',
    nicknamePlaceholder: 'How should we call you?',
    login: 'Log in',
    register: 'Sign up',
    logout: 'Log out',
    logoutConfirm: 'Log out of MenuLoop?',
    tryDemo: 'Try Demo Account',
    tryDemoHint: 'Explore MenuLoop instantly with the demo family.',
    noAccount: "Don't have an account?",
    haveAccount: 'Already have an account?',
    switchToRegister: 'Create one',
    switchToLogin: 'Log in',
    loggingIn: 'Logging in...',
    registering: 'Creating account...',
    loggedOut: 'You have been logged out.',
    welcomeBack: 'Welcome back, {name}!',
    accountCreated: 'Account created. Welcome, {name}!',
    adminBadge: 'Admin',
    memberBadge: 'Member',

    // ---------------------------------------------------------------
    // UI01 - login / register screen (prototype screens 1 and 2).
    // contract 02 sectionA v1.5.0 moved the account field from `username` to
    // `email`, so the labels below are the prototype's, verbatim.
    // Validation strings live here rather than in `error` because the
    // `error` group is owned by another file-owner this round.
    // ---------------------------------------------------------------
    brandTagline: 'Good food, decided together.',
    signInHeading: 'Welcome back',
    signInSubheading: 'Sign in to plan your next meal together.',
    registerHeading: 'Create an account',
    registerSubheading: 'Use an email address to join your household.',
    email: 'Email address',
    emailPlaceholder: 'you@example.com',
    displayName: 'Display name',
    displayNamePlaceholder: 'e.g. Mia Park',
    confirmPassword: 'Confirm password',
    confirmPasswordPlaceholder: 'Re-enter your password',
    passwordHint: 'At least 8 characters',
    forgotPassword: 'Forgot password?',
    // v1.13.0: forgot-password flow (email code → new password → back to login).
    forgotHeading: 'Reset your password',
    forgotSubheading: 'Enter your email and we will send you a verification code.',
    verificationCode: 'Verification code',
    verificationCodePlaceholder: '6-digit code',
    sendCode: 'Send code',
    sendingCode: 'Sending...',
    codeSent: 'If that email is registered, a verification code has been sent.',
    resendCode: 'Resend code in 60s',
    newPassword: 'New password',
    resetAction: 'Reset password',
    resetting: 'Resetting...',
    backToSignIn: 'Back to sign in',
    errCodeRequired: 'Enter the verification code.',
    errNewPasswordRequired: 'Enter your new password.',
    errNewPasswordMin8: 'Password must be at least 8 characters.',
    resetSuccess: 'Password updated. Please sign in with your new password.',
    signIn: 'Sign in',
    signingIn: 'Signing in...',
    createAccount: 'Create an account',
    createAccountAction: 'Create account',
    newToMenuLoop: 'New to MenuLoop?',
    displayNameNote: 'Your household sees your display name, not your email.',
    showPassword: 'Show password',
    hidePassword: 'Hide password',
    errEmailRequired: 'Enter your email address.',
    errEmailInvalid: 'Enter a valid email address.',
    errPasswordRequired: 'Enter your password.',
    errPasswordMin8: 'Password must be at least 8 characters.',
    errConfirmRequired: 'Re-enter your password.',
    errConfirmMismatch: 'Passwords do not match.',
    errDisplayNameRequired: 'Enter a display name.',
  },

  // -----------------------------------------------------------------
  // UI02 - /setup. Prototype screens 3-6, verbatim.
  // The prototype says "household" on this flow and "family" in the API;
  // the user-facing copy keeps the prototype's word.
  // -----------------------------------------------------------------
  setup: {
    title: 'Set up your family',
    subtitle: 'Share a fridge, meal plans and shopping lists.',
    accountSetup: 'Account setup',
    headingLine1: 'Set up your',
    headingLine2: 'household',

    // Screen 3 - create card
    createTitle: 'Create a household',
    createHint: 'Start a shared space for your family.',
    create: 'Create household',
    creating: 'Creating...',
    sheetSubtitle: "You'll be the household admin.",
    familyName: 'Household name',
    familyNamePlaceholder: 'e.g. The Park household',
    sheetInfo: 'You can invite others once your shared space is ready.',

    // Screen 3 - join card
    joinTitle: 'Join a household',
    joinHint: 'Enter an invite code from a member.',
    inviteCode: 'Invite code',
    inviteCodePlaceholder: 'Enter code',
    join: 'Join household',
    joining: 'Joining...',

    // Screen 5 - confirmation dialog
    confirmTitle: 'Join this household?',
    confirmSubtitle: 'You will join as a member.',
    confirmCodeNote: "Make sure this code came from someone you know.",

    // Screen 6 - the code is unusable (40402)
    expiredTitle: 'Invite expired',
    expiredSubtitle: 'Ask a household member for a new code.',
    expiredCardTitle: "This code can't be used",
    expiredCardBody: 'Enter a current code to join the household.',
    expiredNote: 'Invite codes can expire or be replaced.',
    tryAnotherCode: 'Try another code',
    backToJoin: 'Back to the invite code',

    // Create success - the invite code reveal.
    // Required by the page-and-route spec (UI02): show the invite code after
    // a successful create, and guide the user to invite members. A new admin has
    // nobody to ask for the code, so the app hands it to them before they leave.
    createdTitle: 'Your household is ready',
    createdSubtitle: 'Share this code so your family can join.',
    createdKicker: 'Invite code',
    createdNote: 'Find this code again any time under Household.',
    copyCode: 'Copy invite code',
    copied: 'Code copied',
    copyFailed: 'Could not copy. Select the code and copy it manually.',
    continueToHome: 'Continue to MenuLoop',

    // Local validation. The 40001 message from the server wins when present;
    // these only cover the empty-input case, which is caught before the request.
    errNameRequired: 'Enter a household name.',
    errCodeRequired: 'Enter an invite code.',

    // Legacy keys kept for callers that already reference them.
    created: 'Household created.',
    joined: 'You have joined the household.',
    inviteCodeLabel: 'Invite code',
    shareInvite: 'Share this code with your family members.',
  },

  home: {
    title: 'Home',
    currentMenu: 'Current menu',
    expiringSoon: 'Expiring soon',
    todo: 'To-dos',
    quickActions: 'Quick actions',
    pendingVotes: 'Pending votes',
    pendingPurchases: 'Pending purchases',
    pendingFeedbacks: 'Pending feedback',
    addIngredient: 'Add ingredient',
    generateMenu: 'Generate menu',
    voteNow: 'Vote now',
    emptyMenu: 'No menu yet. Generate one to get started.',
    emptyFridge: 'Your fridge is empty. Add your first ingredient.',
    expiresToday: 'Expires today',
    expiresIn: 'Expires in {count} days',
    expired: 'Expired',

    /* ---- UI03 /: the dashboard's own copy (B01-B04) ---- */

    // States. `emptyMenu` / `emptyFridge` above are the contract 05 section6
    // sentences and are used VERBATIM - do not reword them here.
    loading: 'Loading your household...',
    failedTitle: "Couldn't load your household",
    retryHint: 'Check your connection and try again.',

    // Screen 77 - the first-run variant, shown only when the household has no
    // menu, nothing expiring and no open tasks.
    welcomeTitle: 'Your household is ready',
    welcomeBody: 'Add a few ingredients or plan your first dinner.',

    // B01.
    viewMenu: 'Open menu',
    dinnerVote: 'Dinner vote',
    voteHint: 'Voting is open.',
    mealCount: '{count} dishes',

    // B02.
    viewFridge: 'View fridge',

    // B03 - one hint per entry, so the count means something.
    pendingVotesHint: 'A household vote is open.',
    pendingPurchasesHint: 'Items still to buy.',
    pendingFeedbacksHint: 'Meals waiting to be rated.',
    allCaughtUp: 'Nothing waiting for you right now.',

    // Diners line (B01). `expectedDiners` lives in `menu` and is re-used; the
    // singular form is spelled out here because "{count} diners" reads wrong at 1.
    dinersHint: 'Planned portions for this meal.',
    dinersOne: '1 diner',
    dinersMany: '{count} diners',
    noDishes: 'No dishes listed',

    // B.2: the member has already voted but the cycle is still open. Without
    // this branch the home card kept offering "Vote now" to someone who had
    // just voted, which reads as if the vote was lost.
    voteDone: 'Your vote is in',
    voteDoneHint: 'Waiting for the rest of the household.',
    changeVote: 'Change vote',
  },

  fridge: {
    title: 'Fridge',
    empty: 'Your fridge is empty. Add your first ingredient.',
    addTitle: 'Add ingredient',
    editTitle: 'Edit batch',
    name: 'Ingredient name',
    namePlaceholder: 'e.g. Egg',
    quantity: 'Quantity',
    unit: 'Unit',
    category: 'Category',
    expiryDate: 'Expiry date',
    storageLocation: 'Storage location',
    normalTab: 'All',
    clearanceTab: 'Use first',
    normal: 'Normal',
    nearExpiry: 'Near expiry',
    expired: 'Expired',
    batchCount: '{count} batches',
    added: 'Ingredient added.',
    updated: 'Batch updated.',
    removed: 'Batch removed.',
    confirmRemove: 'Remove this batch?',
    voiceInput: 'Voice input',
    naturalInput: 'Describe in words',
    naturalInputPlaceholder: 'e.g. 3 eggs expiring next Monday',
    parsedTitle: 'Review before saving',
    emptyClearance: 'Nothing needs using up right now.',

    /* ---- UI04 /fridge: controls, sheets and states added by fe-fridge ---- */

    // Ruling C-c: the two P1 entries stay visible but disabled, with this tooltip.
    aiUnavailableTooltip: 'AI feature unavailable, use manual mode',
    aiHint: 'AI features are unavailable right now. Use the manual form instead.',

    // Heading + tabs.
    subtitle: 'What your household has on hand.',
    clearanceSubtitle: 'Start dinner with food closest to its use-by date.',

    // C07 filters (Screen 24).
    searchPlaceholder: 'Search by ingredient name',
    allCategories: 'All categories',
    allStatuses: 'All statuses',
    clearFilters: 'Clear filters',
    storageStatusLabel: 'Stock status',

    // Loading / error states (Screens 67 / 66).
    loadingTitle: 'Loading your fridge...',
    failedTitle: "Couldn't load your fridge",

    // "Use 2 ingredients soon" teaser + clearance board (Screens 18 / 19).
    useSoonTeaser: 'Use {count} ingredients soon',
    useSoonHint: 'Build a meal around them.',
    findMeals: 'Find meals to use them',
    useBy: 'Use by',
    unavailable: 'Unavailable',
    needsAttention: 'Needs attention',
    expiredHint: 'Expired batches are excluded from meal suggestions.',
    useFirstHeading: 'Use it first',
    planUsable: 'Plan with usable food',
    quickAdd: 'Quick add',

    // Batch row + admin actions.
    editBatch: 'Edit batch',
    discardBatch: 'Discard batch',
    editBatchOf: 'Edit batch of {name}',
    discardBatchOf: 'Discard batch of {name}',
    editSubtitle: '{name} - use by {date}',

    // Add / edit sheet (Screens 20 / 22).
    addHint: 'Add a new batch to your shared fridge.',
    selectCategory: 'Choose a category',
    selectUnit: 'Choose a unit',
    expiryHint: 'Use-by dates help MenuLoop suggest meals for ingredients you need to use first.',
    saveIngredient: 'Save ingredient',
    saveChanges: 'Save changes',
    nameRequired: 'Enter an ingredient name.',
    categoryRequired: 'Choose a category.',
    adminHint: 'Only an admin can change the fridge.',

    // Discard dialog (Screen 23).
    removeBody: '{name} - {quantity} {unit}. It will be removed from available stock.',
    reason: 'Reason',
    reasonPastDate: 'Past use-by date',
    reasonSpoiled: 'Spoiled',
    reasonOther: 'Other',
  },

  recommend: {
    title: 'Smart recommendation',
    generate: 'Generate candidates',
    regenerate: 'Regenerate',
    generating: 'Generating...',
    empty: 'Not enough data. Add ingredients first.',
    shortfall: 'Only {count} candidates available this time.',
    usesExpiring: 'Uses {count} expiring ingredients',
    usableIngredients: 'Available in stock',
    missingIngredients: 'Still missing',
    memoryHint: 'Family memory',
    scene: 'Scene',
    sceneNormal: 'Normal',
    sceneClearance: 'Use up stock',
    sceneQuick: 'Quick meal',
    sceneGathering: 'Gathering',
    adjust: 'Adjust candidates',
    addCandidate: 'Add dish',
    removeCandidate: 'Remove',
    historyReuse: 'Reuse from history',
    confirmCandidates: 'Continue to voting setup',
    selected: '{count} selected',
  },

  vote: {
    title: 'Vote',
    want: 'Want',
    okay: 'Okay',
    no: "Don't want",
    empty: 'No active voting right now.',
    progress: '{voted} of {total} voted',
    deadline: 'Voting closes in {time}',
    closed: 'Voting has closed.',
    submitted: 'Your votes are saved.',
    changeable: 'You can change your votes until the deadline.',
    excluded: 'Excluded (allergy/diet restriction)',
    excludedReason: 'Excluded: {reason}',
    softVetoReason: 'Why not?',
    reasonTired: 'Tired of it',
    reasonDislike: "Don't like it",
    notVotedYet: 'Not voted yet',
    quorumNeeded: 'At least {count} members must vote.',
  },

  result: {
    title: 'Decision result',
    highConsensus: 'High consensus',
    disputed: 'Disputed',
    notRecommended: 'Not recommended',
    excluded: 'Excluded',
    avgScore: 'Average score',
    votes: 'Votes',
    excludedTitle: 'Excluded dishes',
    excludedReason: 'Reason: {reason}',
    confirmMenu: 'Confirm menu',
    confirmed: 'Menu confirmed.',
    restart: 'Restart voting',
    restartConfirm: 'Restart this voting round?',
    quorumNotMet: 'Not enough members voted ({voted} of {required}).',
    noValidCandidates: 'No valid candidates to confirm.',
    waitingSettle: 'Waiting for the voting to be settled.',
  },

  menu: {
    title: 'Menu',
    date: 'Date',
    mealType: 'Meal type',
    breakfast: 'Breakfast',
    lunch: 'Lunch',
    dinner: 'Dinner',
    requiredIngredients: 'Required ingredients',
    markComplete: 'Mark as done',
    markCancelled: 'Cancel meal',
    completing: 'Completing...',
    completeTitle: 'Confirm what was used',
    completed: 'Meal completed. Stock updated.',
    cancelled: 'Meal cancelled. No stock was deducted.',
    confirmCancel: 'Cancel this meal? Nothing will be deducted from stock.',
    statusPending: 'Pending',
    statusCompleted: 'Completed',
    statusCancelled: 'Cancelled',
    empty: 'No confirmed menu yet.',
    rateThisMeal: 'Rate this meal',
    expectedDiners: '{count} diners',

    /* ---- UI08 /menu/detail/:menuId (module F, contract 02 sectionF) ---- */

    // Screens 14 / 121 - heading + hero. The hero kicker is uppercased by CSS, so
    // the copy stays in sentence case and never repeats a SHOUTING literal.
    eyebrow: 'This week',
    // The prototype's hero line is "TUE, DEC 1 - DINNER FOR 3"; `.subtitle` is
    // upper-cased by CSS, so `{meal}` stays in sentence case here.
    heroKicker: '{date} - {meal} for {count}',
    dinersOne: '1 diner',
    dinersMany: '{count} diners',
    dinersLabel: 'diners',
    cancelAction: 'Cancel meal',
    keepMeal: 'Keep meal',
    openFeedback: 'Rate this meal',

    // Screen 14/121 - "Who's cooking?" card (F10). "No cook yet" is the
    // prototype's own phrase and the only state the unclaimed card may show.
    whosCooking: 'Who is cooking?',
    noCookYet: 'No cook yet',
    noCookHint: 'Claim this dinner to let others know.',
    illCook: "I'll cook",
    claiming: 'Claiming...',
    cookingByYou: 'You are cooking',
    cookingBy: '{name} is cooking',
    claimedToast: 'You are on cooking duty.',
    unknownCook: 'Another member',
    claimFailed: 'Could not claim this dinner.',

    // Screen 14 - "Before dinner" list. The count is the number of PENDING rows
    // in the shopping list, which the server owns.
    beforeDinner: 'Before dinner',
    pickUpIngredients: 'Pick up {count} ingredients',
    pickUpIngredientsOne: 'Pick up 1 ingredient',
    pickUpDone: 'Nothing left to buy for this dinner',
    pickUpHint: 'Open the shopping list',
    checkWhatYouUsed: 'Check what you used',
    checkWhatYouUsedHint: 'Log actual amounts after cooking',

    // Screen 50 / 123 - "Log what you used". The form is pre-filled from the
    // recipe by the server; the user may edit, and the response's
    // `consumptions` is what the deduction actually used.
    logDinner: 'Log dinner',
    logUsedTitle: 'Log what you used',
    logSubtitle: '{date} - {meal} for {count}',
    actualQuantities: 'Actual quantities',
    fromYourFridge: 'From your fridge',
    editQuantityOf: 'Quantity of {name}',
    markDinnerCooked: 'Mark dinner cooked',
    logInfo: 'Check the amounts before updating your inventory.',
    logConfirmTitle: 'Mark dinner as cooked?',
    logConfirmBody: 'This saves the quantities used and updates inventory.',
    reviewFirst: 'Review first',
    markCooked: 'Mark cooked',
    loggingMeal: 'Saving...',
    loggedToast: 'Dinner logged. Stock updated.',
    noIngredientsToLog: 'No ingredient amounts to confirm for this dish.',
    dishCount: '{count} dishes',
    dishCountOne: '1 dish',
    noMeals: 'No dishes listed for this menu.',

    // Cancel. The two consequences must be stated: nothing is deducted, and the
    // meal cannot be rated (04 section12).
    cancelTitle: 'Cancel this meal?',
    cancelBody: "Nothing will be deducted from stock, and a cancelled meal can't be rated.",
    cancelling: 'Cancelling...',
    cancelToast: 'Meal cancelled. No stock was deducted.',

    // `menuStatus` is derived server-side (04 section17). These are the badge
    // labels; the view never recomputes the status from `meals[]`.
    menuStatusPending: 'To cook',
    menuStatusInProgress: 'In progress',
    menuStatusCompleted: 'Completed',
    menuStatusCancelled: 'Cancelled',
    menuStatusPartial: 'Partly done',
    finishedNote: 'This menu is finished. Nothing left to execute.',

    // States. `empty` above is the contract 05 section6 sentence.
    pageTitle: 'Dinner plan',
    dishesHeading: 'Dishes',
    usedHeading: 'What you used',
    deductedHeading: 'Taken from stock',
    deductedLine: '{quantity} {unit}',
    cancelledNote: "Nothing was deducted from stock, and this meal can't be rated.",
    loadingTitle: 'Loading this menu...',
    failedTitle: "Couldn't load this menu",
    loadFailedHint: 'Check your connection and try again.',
    notFound: "That menu isn't available in this household.",
    requiredHint: 'These quantities come from the recipes.',
    backToHome: 'Back to home',
    completeHint: 'This deducts these amounts from your fridge.',
    doneHeading: 'Done',
  },

  shopping: {
    title: 'Shopping',
    empty: 'No shopping list yet. Confirm a menu first.',
    generate: 'Generate list',
    generating: 'Generating...',
    addItem: 'Add item',
    required: 'Needed',
    inStock: 'From stock',
    toBuy: 'To buy',
    unitConfirm: 'Please confirm the unit',
    unitConfirmHint: 'This ingredient is needed in more than one unit. Check this line.',
    markPurchased: 'Mark purchased',
    purchaseTitle: 'How much did you buy?',
    actualQuantity: 'Actual quantity',
    purchased: 'Item bought and added to your fridge.',
    updated: 'Shopping item updated.',
    statusPending: 'To buy',
    statusPurchased: 'Bought',
    statusCancelled: 'Cancelled',
    groupedBy: 'By category',
    totalItems: '{count} items',

    /* ---- UI09 /shopping (module F, contract 02 sectionF v1.10.0) ---- */

    // Screen 44 - heading + summary card. `shoppingSubtitle` is the prototype's
    // own sentence: the amounts are already net of stock, which is the whole
    // point of the server-computed `purchaseQuantity`.
    shoppingTitle: 'Shopping list',
    shoppingSubtitle: 'Amounts account for what is in your fridge.',
    itemsToBuy: '{count} items to buy',
    itemsToBuyOne: '1 item to buy',
    itemsToBuyNone: 'Nothing left to buy',
    itemsChecked: '{count} items checked',
    itemsCheckedOne: '1 item checked',
    toBuyHeading: 'To buy',
    atHomeHeading: 'Already at home',
    boughtHeading: 'Bought',
    allCovered: 'Everything on this list is covered by stock.',

    // Row-level affordances.
    coveredByStock: 'Covered by your stock',
    markBought: 'Mark {name} as bought',
    markNotBought: 'Move {name} back to the list',
    openItem: 'Open {name}',
    manualBadge: 'Added by you',
    unitConfirmBadge: 'Check unit',

    // Screen 47 - confirm purchases dialog (F06). `expiryOptionalHint` must state
    // the server default (ruling F-c: today + 7) so a blank field is not a
    // surprise "expires someday" batch.
    confirmPurchases: 'Confirm purchases',
    confirmTitle: 'Add to your fridge?',
    confirmSubtitle: 'Check the amounts you bought.',
    addToInventory: 'Add to inventory',
    addingToInventory: 'Adding...',
    expiryLabel: 'Use-by date',
    expiryOptionalHint: 'Leave this blank and it will expire in 7 days (by {date}).',
    expiryInvalid: 'Enter a valid date.',
    expiryInPast: 'Use-by date cannot be in the past.',
    purchasedToast: 'Groceries added to your fridge.',
    purchasedToastWithExpiry: 'Added to your fridge. Use by {date}.',
    purchaseFailed: 'Could not add this item to your fridge.',
    nothingToConfirm: 'Nothing is checked yet. Tick the items you bought.',

    // Screen 46 - add item drawer.
    addTitle: 'Add a shopping item',
    addSubtitle: "Add something outside tonight's menu.",
    itemPlaceholder: 'e.g. Oat milk',
    addToList: 'Add to shopping list',
    addedToast: 'Item added to the list.',
    addFailed: 'Could not add this item.',
    addIngredientRequired: 'Choose an ingredient.',
    addQuantityRequired: 'Enter a valid quantity greater than 0.',
    chooseIngredient: 'Choose an ingredient',
    noIngredients: 'No ingredients available.',
    noteLabel: 'Note',
    notePlaceholder: 'e.g. plain, unsweetened',

    // Screen 48 - "menu changed" reconciliation dialog (F07 / ruling F-d).
    menuChanged: 'Update shopping list?',
    menuChangedBody: 'Refresh the list against your current menu and stock.',
    menuChangedHint: 'Only unbought rows change. Bought and hand-added rows stay as they are.',
    refreshList: 'Refresh list',
    refreshing: 'Refreshing...',
    review: 'Review',
    changedUpdated: '{count} updated',
    changedAdded: '{count} added',
    changedCancelled: '{count} removed',
    changedUntouched: '{count} unchanged',
    changedNone: 'Nothing changed. Your list is up to date.',
    refreshedToast: 'Shopping list refreshed.',

    // Screen 45 - single item detail (three columns + allocations).
    detailNeeds: 'Recipe needs',
    detailInFridge: 'In the fridge',
    detailStillToBuy: 'Still to buy',
    stockUsedInPlan: 'Stock used in this plan',
    reserved: 'Reserved',
    reservedQuantity: '{quantity} {unit} reserved',
    allocationUseBy: 'Use by {date}',
    allocationExpired: 'Past its date',
    noAllocations: 'Nothing from your stock is used for this item.',
    buyQuantity: 'Buy quantity',
    saveItem: 'Save shopping item',
    savedToast: 'Shopping item saved.',
    saveFailed: 'Could not save this item.',

    // Empty / loading / error states. `empty` above is the contract 05 section6
    // sentence and is used verbatim - do not reword it.
    emptyHint: 'Generate a list once a menu is confirmed.',
    loadingTitle: 'Loading your shopping list...',
    failedTitle: "Couldn't load your shopping list",
    generateFailed: 'Could not generate the shopping list.',
    generatedToast: 'Shopping list ready.',
    cancelItem: 'Remove item',
    confirmCancelItem: 'Remove this item from the list?',

    /* ---- Landed from the view while wiring UI09 ---- */

    // The add-item form's unit field label ("Unit"), and the stock-intake note
    // shown in Screen 47's confirmation dialog.
    unitLabel: 'Unit',
    purchaseHint: 'These amounts are added to your fridge as new batches.',
    // Shown when there is no confirmed menu yet, so "Generate list" would have
    // nothing to work from.
    planFirst: 'Plan a dinner first',
    refreshUnavailable: 'Refresh needs a confirmed menu first.',
  },

  feedback: {
    title: 'Meal feedback',
    love: 'Make again',
    okay: 'Okay',
    never: "Don't make again",
    reason: 'Any reason?',
    reasonTooSpicy: 'Too spicy',
    reasonTooSalt: 'Too salty',
    reasonTired: 'Tired of it',
    reasonHardToCook: 'Hard to cook',
    reasonPortion: 'Portion size',
    reasonOther: 'Other',
    submit: 'Submit feedback',
    submitted: 'Thanks! Your feedback helps the next recommendation.',
    empty: 'No pending feedback.',
    onlyCompleted: 'Only completed meals can be rated.',

    /* ---- UI10 /menu/feedback/:mealId (screens 52/53/126/127/128) ---- */

    // The three rating cards from screen 52, verbatim. `enumLabels.rating`
    // maps the server enum (LOVE / OKAY / NEVER) onto these strings so every
    // screen uses the same copy.
    makeItAgain: 'Make it again',
    itWasOkay: 'It was okay',
    skipItNextTime: 'Skip it next time',
    howWasDinner: 'How was dinner?',
    dinnerHint: 'Your feedback helps plan the next meal.',
    cookedTonight: 'COOKED TONIGHT',
    eatItAgain: 'Would you eat it again?',
    noteOptional: 'Note (optional)',
    notePlaceholder: 'Anything you would like to add?',
    whatDidntWork: "What didn't work?",
    saveFeedback: 'Save feedback',
    savingFeedback: 'Saving feedback...',
    updateFeedback: 'Save changes',
    editedToast: 'Feedback updated.',
    loadingTitle: 'Loading this meal...',
    failedTitle: "Couldn't load this meal",
    genericError: 'Something went wrong.',
    backToMeals: 'Back to meals',
    // 40930: a cancelled (or not-yet-completed) meal can never be rated.
    // The heading is ours; the detail line below is the BACKEND message.
    cannotRateTitle: "This meal can't be rated",
    cannotRateHint: 'A meal can only be rated after it has been cooked.',
    onlyCompletedDetail: 'A meal can only be rated after it has been cooked.',
    unknownDish: 'Dish',
    notFoundMessage: "That meal isn't available in this household.",
    chooseOne: 'Choose how you felt before saving.',
    reasonInfo: 'Reasons and notes are separate from allergy or dietary settings.',
  },

  family: {
    title: 'Family',
    members: 'Members',
    inviteCode: 'Invite code',
    refreshInviteCode: 'Generate new code',
    refreshConfirm: 'Generate a new invite code? The old one stops working immediately.',
    refreshed: 'New invite code generated.',
    removeMember: 'Remove',
    removeConfirm: 'Remove {name} from this family?',
    removed: 'Member removed.',
    preferences: 'My dietary preferences',
    tasteTags: 'Taste',
    favoriteIngredients: 'Favorite ingredients',
    allergies: 'Allergies',
    longTermAvoids: 'Long-term avoids',
    allergiesHint: 'Dishes containing these are always excluded for you.',
    saved: 'Preferences saved.',
    tasteTitle: 'Taste memory',
    tasteEmpty: 'No taste history yet.',
    familyLikes: 'Family favorites',
    familyDisputed: 'Disputed dishes',
    statsTitle: 'Overview',
    onlyAdmin: 'Admin only',

    /* ---- UI11 /family: members, invite code, dietary preferences ---- */

    // Page heading. `title` above is the toolbar label; this one is the H1 when
    // `/families/current` has not answered yet (or returns no name).
    pageTitle: 'Household',
    subtitleOne: '1 member - You are {role}',
    subtitleMany: '{count} members - You are {role}',
    roleAdmin: 'Admin',
    roleMember: 'Member',
    you: 'You',
    unknownMember: 'Member',
    joined: 'Joined {date}',
    joinedUnknown: 'Join date unavailable',

    // Member list states.
    membersEmpty: 'No members to show yet.',
    membersLoading: 'Loading members...',
    membersFailed: 'Could not load the member list.',
    householdFailed: 'Could not load your household.',

    // Sectioned household screen (prototype sectioning, decision 2026-12).
    membersHeading: 'Household members',
    prefsSection: 'Taste and preferences',
    prototypeSection: 'Prototype',
    viewAllMembers: 'View all {count} members',
    switchAction: 'Switch',
    switchTitle: 'Switch account?',
    switchConfirmBody:
      'Switching signs you out and returns you to the sign-in page, where you can log in as another member.',
    switchConfirmAction: 'Sign out',
    logOutFailed: 'Could not sign out.',
    openAction: 'Open',
    editAction: 'Edit',
    resetAction: 'Reset',
    tasteMemoryRow: 'Taste memory',
    tasteMemoryRowHint: 'Ratings, pauses and household favorites',
    dietaryRow: 'Dietary restrictions',
    dietaryRowHint: 'An exact match excludes a dish for this member',
    activityRow: 'Household activity',
    activityRowHint: 'Data overview for this household',
    settingsRow: 'Settings',
    settingsRowHint: 'Household name, username, avatar and password',
    resetDemoRow: 'Reset demo',
    resetDemoRowHint: 'Restore the sample household',
    resetDemoConfirmBody:
      'The demo household\u2019s menus, votes, inventory and feedback are rebuilt from the sample data. Your account stays signed in.',
    resetDemoDone: 'Demo household restored.',

    // Remove member. The button is hidden for MEMBER; these strings explain why
    // a visible button is disabled (the backend would answer 40921 / 40920).
    removeSelfNote: "You can't remove yourself.",
    removeLastAdminNote: "This is the only admin. Make someone else admin first.",
    removeMemberConfirmBody:
      '{name} will lose access to this household. Past votes and feedback stay in the household history.',

    // Invite code block.
    inviteHelp: 'Share this code with people you want to add.',
    inviteResetNote: 'A new code stops the current one from working immediately.',
    inviteMissing: 'No invite code available.',
    inviteLoading: 'Loading code...',
    refreshing: 'Generating...',

    // Dietary preferences (A06). The two groups are deliberately NOT the same
    // kind of control: one ranks dishes, the other removes them.
    softGroup: 'Soft signals',
    softGroupHint: 'Used to rank dishes you may enjoy higher. Nothing is excluded.',
    tasteTagsHint: 'Flavours you like, e.g. spicy or sour.',
    favoritesHint: 'Ingredients you want to see more often.',
    longTermAvoidsHint: 'Ingredients to keep out of your meals for good.',
    hardGroup: 'Hard filters',
    hardGroupHint:
      'Dishes containing anything listed here are removed from your recommendations. Never overridden.',
    hardBadge: 'Always applied',
    prefsLoading: 'Loading your preferences...',
    prefsFailed: 'Could not load your preferences.',
    tagPlaceholder: 'Type, then press Enter',
    tagEmpty: 'Nothing added yet.',
    removeTag: 'Remove {tag}',
    addTag: 'Add {label}',
    savePreferences: 'Save preferences',
    unsavedHint: 'Changes are only applied after you save.',

    // /family/dietary (UI11a) — the standalone preference editor.
    dietaryHeading: 'Dietary restrictions',
    dietarySubheading: 'An exact match excludes a dish for this member.',

    /* ---- UI12 /family/taste (screens 54-57, 129-131) ---- */

    // Screen 54 - tabs and sections.
    tabHousehold: 'Household',
    tabMyFeedback: 'My feedback',
    householdFavorites: 'Household favorites',
    householdFavoritesEmpty: 'No household favorites yet.',
    wouldMakeAgain: '{count} members would make it again',
    wouldMakeAgainOne: '1 member would make it again',
    takingABreak: 'Taking a break',
    takingABreakEmpty: 'Nobody is taking a break right now.',
    untilDate: 'Until {date}',
    dietaryRestrictions: 'Dietary restrictions',
    dietaryRestrictionsHint: 'Manage permanent allergies and ingredients to avoid.',
    manageRestrictions: 'Manage restrictions',
    disputedDishes: 'Mixed opinions',
    disputedEmpty: 'No disputed dishes right now.',

    // Screen 56/57/131 - personal history.
    myFeedbackHeading: 'My feedback',
    myFeedbackHint: 'Review and edit your past ratings.',
    myFeedbackEmpty: 'No feedback yet. Rate a finished meal to start your taste memory.',
    myFeedbackLoading: 'Loading your feedback...',
    myFeedbackFailed: "Couldn't load your feedback",
    editRating: 'Edit rating',
    removeRating: 'Remove rating',
    editPreference: 'Edit preference',
    saveChanges: 'Save changes',
    reasonLabel: 'Reason',
    noReason: 'No reason given',
    noteLabel: 'Note',
    noNote: 'No additional notes',
    ratedAt: 'Rated {date}',
    deleteRatingTitle: 'Delete this rating?',
    deleteRatingBody: 'Your rating for {name} will be removed from taste memory.',
    deleteRatingInfo: 'The completed dinner still stays in meal history.',
    keepRating: 'Keep rating',
    removeRatingAction: 'Delete rating',
    ratingRemoved: 'Rating removed.',
    changesSaved: 'Changes saved.',
    loadFailedGeneric: 'Something went wrong.',
    retryHint: 'Check your connection and try again.',
    favoritesCount: '{count} favorites',
    oneFavorite: '1 favorite',
    breakCount: '{count} on a break',
    oneBreak: '1 on a break',
    ratingCount: '{count} ratings',
    oneRating: '1 rating',
    ratingLabel: 'Rating',
    eyebrow: 'Household',
    tasteSubtitle: 'Past feedback shapes future suggestions.',
    loadingTitle: 'Loading taste memory...',
    failedTitle: "Couldn't load taste memory",
    disputedBadge: 'Mixed',

    /* ---- UI13 /family/stats (screens 62 / 134, module H, contract 02 §H) ---- */
    // `statsTitle` above is the toolbar label; this namespace holds every
    // user-facing string the overview itself renders. All rates/counts are
    // server-owned — only these labels are local.
    stats: {
      title: 'Data overview',
      subtitle: 'How your household uses food, rates dishes and completes decisions.',
      loading: 'Loading your overview...',
      failed: "Couldn't load your overview",
      retry: 'Retry',
      ingredientUtilization: 'Ingredient utilization',
      recipePreference: 'Recipe preference',
      decisionCompletion: 'Decision completion',
      period: 'Period',
      days: 'Last {count} days',
      daysShort: '{count}d',
      utilization: 'Utilization rate',
      expiringBatches: 'Expiring batches',
      consumedBatches: 'Consumed',
      byCategory: 'By category',
      noCategory: 'Uncategorized',
      topLoved: 'Most loved',
      disputed: 'Mixed opinions',
      noLoved: 'No dishes have two or more votes to make them again yet.',
      noDisputed: 'No dishes have both "make again" and "never" ratings yet.',
      loveCount: '{count} loved',
      neverCount: '{count} never',
      totalCycles: 'Total cycles',
      confirmedCycles: 'Confirmed',
      restartedCycles: 'Restarted',
      averageParticipation: 'Average participation',
      highConsensus: 'High consensus',
      noData: 'No data available yet.',
      of: '{consumed} of {total}',
      countDishes: '{count} dishes',
      countCycles: '{count} cycles',
      countCategories: '{count} categories',
    },
  },

  /* ---- UI05-rework: "This week" landing + dish library (2026-12) ---- */
  week: {
    title: 'This week',
    scheduleTitle: '{date} meal schedule',
    planMeal: 'Plan a meal',
    daysLabel: 'Days of this week',
    weekPagerLabel: 'Change week',
    prevWeek: 'Previous week',
    nextWeek: 'Next week',
    backToThisWeek: 'Back to this week',
    loading: 'Loading...',
    libraryTitle: 'Dish library',
    browse: 'Browse',
    searchPlaceholder: 'Search dishes',
    dishesEmpty: 'No dishes found.',
    view: 'View',
    hide: 'Hide',
    noMeal: 'No meal planned',
    vote: 'Vote',
    dish: 'Dish',
    plan: 'Plan',
    familyVote: 'Family vote',
    subtitle: 'Every dish your household can cook, family and preset.',
    librarySubtitle: 'Every dish your household can cook, family and preset.',
    ingredients: 'Ingredients',
    noIngredients: 'No ingredients recorded for this dish.',
    more: 'Showing {shown} of {total} dishes. Refine your search to see more.',
  },

  /* ---- Dish library sections (2026-12: cooked-only local + TheMealDB online) ---- */
  library: {
    title: 'Dish library',
    subtitle: 'What you have cooked, and what the internet suggests.',
    searchPlaceholder: 'Search dishes',
    localTitle: 'Cooked by your household',
    localEmpty: 'Nothing cooked yet. Complete a meal and it will appear here.',
    localEmptySearch: 'No cooked dish matches your search.',
    onlineTitle: 'Online recipes',
    onlineBadge: 'TheMealDB',
    onlineOffline: 'Online recipes are unavailable right now — showing your cooked dishes only.',
    onlineEmpty: 'No online recipe found. Try another word.',
    onlineEmptySearch: 'No online recipe matches your search.',
    onlineSourceNote: 'From TheMealDB — external recipe, not part of your household data.',
    watchVideo: 'Watch the video',
    view: 'View',
    hide: 'Hide',
    ingredients: 'Ingredients',
    noIngredients: 'No ingredients recorded for this dish.',
    more: 'Showing {shown} of {total} dishes.',
  },

  /* ---- UI14 /settings (2026-12) ---- */
  settings: {
    title: 'Settings',
    subtitle: 'Manage your household and account.',
    demoReadOnly: 'This is the demo household. Settings are read-only here because Reset demo restores the sample data.',
    householdSection: 'Household',
    householdName: 'Household name',
    householdNamePlaceholder: 'Enter a household name',
    adminOnlyHint: 'Only the household admin can change the name.',
    accountSection: 'Account',
    username: 'Username',
    usernamePlaceholder: 'Enter a username',
    usernameHint: '3–32 letters, digits or underscore. Changing it does not sign you out.',
    usernameTaken: 'That username is already taken.',
    usernameInvalid: 'Use 3–32 letters, digits or underscore only.',
    avatarSection: 'Avatar',
    avatarPreviewAlt: 'Your avatar',
    chooseFile: 'Choose image',
    removeAvatar: 'Remove',
    avatarHint: 'JPG or PNG. Resized to 256px and stored with your account.',
    avatarTypeError: 'Choose a JPG or PNG image.',
    passwordSection: 'Password',
    passwordHint: 'We will email a verification code to your account, then sign you out when the password is changed.',
    changePassword: 'Change password',
    passwordEmailHint: 'Enter your account email and we will send a six-digit verification code.',
    email: 'Email address',
    emailPlaceholder: 'you@example.com',
    sendCode: 'Send verification code',
    passwordCodeHint: 'Enter the code sent to',
    verificationCode: 'Verification code',
    codePlaceholder: '6-digit code',
    resendCode: 'Resend code',
    resendIn: 'Resend in {seconds}s',
    resendTooSoon: 'Please wait before requesting another code.',
    invalidCode: 'That code is invalid or has expired.',
    newPassword: 'New password',
    newPasswordPlaceholder: 'At least 6 characters',
    confirmPassword: 'Confirm new password',
    confirmPasswordPlaceholder: 'Repeat the new password',
    confirmReset: 'Change password',
    samePassword: 'Choose a password different from your current one.',
    passwordChanged: 'Password changed. Please sign in again.',
    unsavedHint: 'Changes are saved as soon as you confirm.',
    saved: 'Saved.',
    errorGeneric: 'Something went wrong.',
  },

  error: {
    generic: 'Something went wrong.',
    network: 'Network error, please check your connection.',
    timeout: 'Request timed out, please try again.',
    unauthorized: 'Please log in to continue.',
    forbidden: "You don't have permission to do that.",
    notFound: 'Resource not found.',
    server: 'Server error, please retry.',
    aiUnavailable: 'AI unavailable, please use manual mode.',
    usernameRequired: 'Username is required.',
    passwordRequired: 'Password is required.',
    passwordTooShort: 'Password must be at least 6 characters.',
    usernameTooShort: 'Username must be 3-32 characters.',
    usernameInvalid: 'Use letters, numbers and underscores only.',
    nicknameRequired: 'Nickname is required.',
    inviteCodeRequired: 'Invite code is required.',
    familyNameRequired: 'Family name is required.',
    quantityInvalid: 'Enter a valid quantity greater than 0.',
    unitInvalid: 'Choose a unit.',
    expiryInvalid: 'Expiry date cannot be in the past.',
    deadlineInvalid: 'Deadline must be in the future.',
    offlineTitle: 'Connection problem',
    notFoundTitle: 'Page not found',
    notFoundBody: 'The page you are looking for does not exist.',
    backHome: 'Back to home',
  },

  toast: {
    loginFailed: 'Login failed.',
    registerFailed: 'Could not create your account.',
    familyCreateFailed: 'Could not create the family.',
    familyJoinFailed: 'Could not join the family.',
    saveFailed: 'Could not save your changes.',
  },
}

/**
 * Fill `{placeholder}` slots.
 * @param {string} template
 * @param {Record<string, string|number>} [vars]
 * @returns {string}
 */
export function format(template, vars = {}) {
  if (typeof template !== 'string') return ''
  return template.replace(/\{(\w+)\}/g, (_, key) =>
    vars[key] === undefined || vars[key] === null ? `{${key}}` : String(vars[key]),
  )
}

/** Label maps, so a view never builds a label by concatenating enum values. */
export const enumLabels = {
  mealType: {
    BREAKFAST: t.menu.breakfast,
    LUNCH: t.menu.lunch,
    DINNER: t.menu.dinner,
  },
  storageStatus: {
    NORMAL: t.fridge.normal,
    NEAR_EXPIRY: t.fridge.nearExpiry,
    EXPIRED: t.fridge.expired,
  },
  consensus: {
    HIGH_CONSENSUS: t.result.highConsensus,
    DISPUTED: t.result.disputed,
    NOT_RECOMMENDED: t.result.notRecommended,
    EXCLUDED_HARD: t.result.excluded,
  },
  voteChoice: {
    WANT: t.vote.want,
    OKAY: t.vote.okay,
    NO: t.vote.no,
  },
  rating: {
    LOVE: t.feedback.love,
    OKAY: t.feedback.okay,
    NEVER: t.feedback.never,
  },
  purchaseState: {
    PENDING: t.shopping.statusPending,
    PURCHASED: t.shopping.statusPurchased,
    CANCELLED: t.shopping.statusCancelled,
  },
  mealStatus: {
    PENDING: t.menu.statusPending,
    COMPLETED: t.menu.statusCompleted,
    CANCELLED: t.menu.statusCancelled,
  },
  /**
   * `menuStatus` is a DERIVED server field (contract 04 section17, added v1.10.0).
   * The labels live in `t.menu.*` next to the other execution copy; the view maps
   * the enum value through this table and never re-derives the status itself.
   */
  menuStatus: {
    PENDING: t.menu.menuStatusPending,
    IN_PROGRESS: t.menu.menuStatusInProgress,
    COMPLETED: t.menu.menuStatusCompleted,
    CANCELLED: t.menu.menuStatusCancelled,
    PARTIAL: t.menu.menuStatusPartial,
  },
  scene: {
    NORMAL: t.recommend.sceneNormal,
    CLEARANCE: t.recommend.sceneClearance,
    QUICK: t.recommend.sceneQuick,
    GATHERING: t.recommend.sceneGathering,
  },
  ingredientCategory: {
    VEGETABLE: 'Vegetable',
    MEAT: 'Meat',
    SEAFOOD: 'Seafood',
    STAPLE: 'Staple',
    FRUIT: 'Fruit',
    CONDIMENT: 'Condiment',
    DAIRY: 'Dairy',
    OTHER: 'Other',
  },
  storageLocation: {
    FRIDGE: 'Fridge',
    FREEZER: 'Freezer',
    ROOM_TEMP: 'Room temperature',
  },
  feedbackReason: {
    TOO_SPICY: t.feedback.reasonTooSpicy,
    TOO_SALTY: t.feedback.reasonTooSalt,
    TIRED_OF_IT: t.feedback.reasonTired,
    HARD_TO_COOK: t.feedback.reasonHardToCook,
    PORTION: t.feedback.reasonPortion,
    OTHER: t.feedback.reasonOther,
  },
}

export default t
