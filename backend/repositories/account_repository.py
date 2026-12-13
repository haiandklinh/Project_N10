from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.exc import IntegrityError
from core.security import create_token, hash_token, get_password_hash
from core.time_utils import now_local
from models.account import Account
from models.refresh_token import RefreshToken


class AccountRepository :
    def __init__(self, db: AsyncSession):
        self.db = db

    async def get_account_by_phone(self, phone_number):
        result = await self.db.execute(
            select(Account)
            .where(Account.phone_number == phone_number)
        )

        return result.scalar_one_or_none()

    async def get_account_by_id(self, account_id):
        result = await self.db.execute(
            select(Account)
            .where(Account.id == account_id)
        )

        return result.scalar_one_or_none()

    async def create_refresh_token(self, account_id):
        token = create_token(account_id,"refresh_token")
        refresh_token = RefreshToken(
            token=hash_token(token),
            id_account=account_id
        )
        self.db.add(refresh_token)

        await self.db.commit()
        await self.db.refresh(refresh_token)

        return token

    async def create_account(self,phone_number , password):
        new_account = Account(
            phone_number = phone_number ,
            password = get_password_hash(password)  ,
            created_at = now_local(),
            status = 'ON'
        )
        try:
            self.db.add(new_account)
            await self.db.commit()
            await self.db.refresh(new_account)
            return new_account

        except IntegrityError:
            await self.db.rollback()
            return None
    async def update_account(self, phone_number, password):
        account = await self.get_account_by_phone(phone_number)

        if account is None:
            return None

        account.password = get_password_hash(password)

        await self.db.commit()
        await self.db.refresh(account)

        return account

    async def update_password_by_id(self, account_id, password):
        account = await self.get_account_by_id(account_id)

        if account is None:
            return None

        account.password = get_password_hash(password)

        await self.db.commit()
        await self.db.refresh(account)

        return account

    async def get_rf_token_by_token(self, refresh_token):
        result = await self.db.execute(
            select(RefreshToken)
            .where(RefreshToken.token == hash_token(refresh_token))
            .order_by(RefreshToken.is_revoked.desc())
        )
        return result.scalars().first()

    async def revoked_refresh_token(self, refresh_token):
        await self.db.execute(
            update(RefreshToken)
            .where(RefreshToken.token == hash_token(refresh_token))
            .values(is_revoked=True)
        )
        await self.db.commit()

    async def revoke_all_refresh_tokens(self, account_id):
        await self.db.execute(
            update(RefreshToken)
            .where(RefreshToken.id_account == account_id)
            .values(is_revoked=True)
        )

        await self.db.commit()