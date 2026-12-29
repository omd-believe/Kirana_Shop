import { readFileSync } from 'node:fs';
import { test, before, after, beforeEach } from 'node:test';
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, deleteDoc, writeBatch } from 'firebase/firestore';

let testEnv;

const SHOP_1 = 'shop-1';
const SHOP_2 = 'shop-2';
const OWNER_UID = 'owner-1';
const MANAGER_UID = 'manager-1';
const CASHIER_UID = 'cashier-1';
const OUTSIDER_UID = 'outsider-1';

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: 'omd-kirana-rules-test',
    firestore: {
      rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8'),
      host: '127.0.0.1',
      port: 8080
    }
  });
});

after(async () => {
  await testEnv?.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'shops', SHOP_1), { id: SHOP_1, ownerUid: OWNER_UID, name: 'Shop 1' });
    await setDoc(doc(db, 'shops', SHOP_1, 'users', OWNER_UID), { role: 'OWNER', isActive: true });
    await setDoc(doc(db, 'shops', SHOP_1, 'users', MANAGER_UID), { role: 'MANAGER', isActive: true });
    await setDoc(doc(db, 'shops', SHOP_1, 'users', CASHIER_UID), { role: 'CASHIER', isActive: true });

    await setDoc(doc(db, 'shops', SHOP_2), { id: SHOP_2, ownerUid: OUTSIDER_UID, name: 'Shop 2' });
    await setDoc(doc(db, 'shops', SHOP_2, 'users', OUTSIDER_UID), { role: 'OWNER', isActive: true });
    await setDoc(doc(db, 'shops', SHOP_2, 'products', 'p2'), { id: 'p2', shopId: SHOP_2, name: 'Other Item' });
  });
});

test('1. Unauthenticated access denied', async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(getDoc(doc(unauthDb, 'shops', SHOP_1)));
  await assertFails(getDoc(doc(unauthDb, 'shops', SHOP_1, 'products', 'p1')));
  await assertFails(setDoc(doc(unauthDb, 'shops', SHOP_1, 'sales', 's1'), { shopId: SHOP_1 }));
});

test('2. Authorized shop owner access allowed & atomic shop bootstrap works', async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  await assertSucceeds(getDoc(doc(ownerDb, 'shops', SHOP_1)));
  await assertSucceeds(setDoc(doc(ownerDb, 'shops', SHOP_1, 'products', 'p1'), { id: 'p1', shopId: SHOP_1, name: 'Parle-G' }));
  await assertSucceeds(setDoc(doc(ownerDb, 'shops', SHOP_1, 'shop_meta', SHOP_1), { id: SHOP_1, name: 'Shop 1' }));

  // Brand-new shop atomic bootstrap
  const newOwnerDb = testEnv.authenticatedContext('brand-new-owner').firestore();
  const batch = writeBatch(newOwnerDb);
  batch.set(doc(newOwnerDb, 'shops', 'shop-new'), { id: 'shop-new', ownerUid: 'brand-new-owner', name: 'New Shop' });
  batch.set(doc(newOwnerDb, 'shops', 'shop-new', 'users', 'brand-new-owner'), { role: 'OWNER', isActive: true });
  await assertSucceeds(batch.commit());

  // Safe retry: re-running bootstrap batch as the existing OWNER evaluates `allow update`,
  // which succeeds idempotently without overwriting ownership, while active membership read succeeds
  const retryBatch = writeBatch(newOwnerDb);
  retryBatch.set(doc(newOwnerDb, 'shops', 'shop-new'), { id: 'shop-new', ownerUid: 'brand-new-owner', name: 'New Shop' });
  retryBatch.set(doc(newOwnerDb, 'shops', 'shop-new', 'users', 'brand-new-owner'), { role: 'OWNER', isActive: true });
  await assertSucceeds(retryBatch.commit());
  await assertSucceeds(getDoc(doc(newOwnerDb, 'shops', 'shop-new', 'users', 'brand-new-owner')));

  // Another user cannot claim an existing shop via bootstrap
  const hijackerDb = testEnv.authenticatedContext('hijacker-uid').firestore();
  const hijackBatch = writeBatch(hijackerDb);
  hijackBatch.set(doc(hijackerDb, 'shops', 'shop-new'), { id: 'shop-new', ownerUid: 'hijacker-uid', name: 'Hijacked' });
  hijackBatch.set(doc(hijackerDb, 'shops', 'shop-new', 'users', 'hijacker-uid'), { role: 'OWNER', isActive: true });
  await assertFails(hijackBatch.commit());
  await assertFails(getDoc(doc(hijackerDb, 'shops', 'shop-new', 'users', 'hijacker-uid')));

  // Unauthenticated bootstrap denied
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const unauthBatch = writeBatch(unauthDb);
  unauthBatch.set(doc(unauthDb, 'shops', 'shop-unauth'), { id: 'shop-unauth', ownerUid: 'anyone', name: 'Unauth' });
  unauthBatch.set(doc(unauthDb, 'shops', 'shop-unauth', 'users', 'anyone'), { role: 'OWNER', isActive: true });
  await assertFails(unauthBatch.commit());
});

test('3. Unauthorized shop access and cross-shop reads/writes denied', async () => {
  const owner1Db = testEnv.authenticatedContext(OWNER_UID).firestore();
  await assertFails(getDoc(doc(owner1Db, 'shops', SHOP_2)));
  await assertFails(getDoc(doc(owner1Db, 'shops', SHOP_2, 'products', 'p2')));
  await assertFails(setDoc(doc(owner1Db, 'shops', SHOP_2, 'sales', 's-cross'), { shopId: SHOP_2 }));
});

test('4. Cashier and manager permissions enforced', async () => {
  const cashierDb = testEnv.authenticatedContext(CASHIER_UID).firestore();
  const managerDb = testEnv.authenticatedContext(MANAGER_UID).firestore();

  // Cashier can create sale & customer, cannot write products or devices
  await assertSucceeds(setDoc(doc(cashierDb, 'shops', SHOP_1, 'sales', 's1'), { id: 's1', shopId: SHOP_1 }));
  await assertSucceeds(setDoc(doc(cashierDb, 'shops', SHOP_1, 'customers', 'c1'), { id: 'c1', shopId: SHOP_1 }));
  await assertFails(setDoc(doc(cashierDb, 'shops', SHOP_1, 'products', 'p1'), { id: 'p1', shopId: SHOP_1 }));
  await assertFails(setDoc(doc(cashierDb, 'shops', SHOP_1, 'devices', 'd1'), { id: 'd1' }));

  // Sales are immutable (no update/delete)
  await assertFails(updateDoc(doc(cashierDb, 'shops', SHOP_1, 'sales', 's1'), { totalAmountPaise: 999 }));
  await assertFails(deleteDoc(doc(cashierDb, 'shops', SHOP_1, 'sales', 's1')));

  // Manager can write products and expenses, cannot update shop or devices
  await assertSucceeds(setDoc(doc(managerDb, 'shops', SHOP_1, 'products', 'p1'), { id: 'p1', shopId: SHOP_1 }));
  await assertSucceeds(setDoc(doc(managerDb, 'shops', SHOP_1, 'expenses', 'e1'), { id: 'e1', shopId: SHOP_1 }));
  await assertFails(setDoc(doc(managerDb, 'shops', SHOP_1, 'devices', 'd1'), { id: 'd1' }));
});

test('5. Self-promotion to OWNER and unauthorized membership creation denied', async () => {
  const cashierDb = testEnv.authenticatedContext(CASHIER_UID).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();

  await assertFails(updateDoc(doc(cashierDb, 'shops', SHOP_1, 'users', CASHIER_UID), { role: 'OWNER' }));
  await assertFails(setDoc(doc(outsiderDb, 'shops', SHOP_1, 'users', OUTSIDER_UID), { role: 'OWNER', isActive: true }));
});

test('6. Invalid shopId payload and unknown collections denied', async () => {
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  await assertFails(setDoc(doc(ownerDb, 'shops', SHOP_1, 'sales', 's-bad'), { shopId: SHOP_2 }));
  await assertFails(setDoc(doc(ownerDb, 'shops', SHOP_1, 'sales', 's-missing'), { totalAmountPaise: 100 }));
  await assertFails(setDoc(doc(ownerDb, 'shops', SHOP_1, 'other', 'x1'), { shopId: SHOP_1 }));
  await assertFails(setDoc(doc(ownerDb, 'random_collection', 'doc1'), { foo: 'bar' }));
});
